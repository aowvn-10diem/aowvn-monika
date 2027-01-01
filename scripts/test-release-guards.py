#!/usr/bin/env python3
"""Chạy đúng hai cửa chặn trong release.yml bằng dữ liệu giả; không ký/build/publish."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
from types import SimpleNamespace
import re
import subprocess
import tempfile
import textwrap
import unittest
from unittest import mock

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / '.github/workflows/release.yml'
TEXT = WORKFLOW.read_text(encoding='utf-8')

def job_block(name):
    """Thân một job trong release.yml (từ `  <tên>:` tới job kế tiếp)."""
    marker = f'\n  {name}:\n'
    start = TEXT.index(marker) + len(marker)
    following = re.search(r'\n  [A-Za-z0-9_-]+:\n', TEXT[start:])
    return TEXT[start:start + following.start()] if following else TEXT[start:]

def job_if(name):
    """Giá trị `if:` của job, đã gộp khối `>-` nhiều dòng và chuẩn hoá khoảng trắng."""
    lines = job_block(name).splitlines()
    index = next(i for i, line in enumerate(lines) if re.match(r'^    if:', line))
    indent = len(lines[index]) - len(lines[index].lstrip())
    parts = [lines[index].split('if:', 1)[1]]
    for line in lines[index + 1:]:
        if not line.strip():
            continue
        if len(line) - len(line.lstrip()) <= indent:
            break
        parts.append(line)
    return ' '.join(' '.join(parts).replace('>-', ' ').split())

def block(step_id):
    pattern = rf'^        id: {step_id}\n.*?^        run: \|\n(.*?)(?=^      - |\Z)'
    found = re.search(pattern, TEXT, re.M | re.S)
    if not found:
        raise AssertionError(f'Thiếu cửa chặn {step_id}')
    return textwrap.dedent(found.group(1))

class Guards(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.cwd = Path(self.tmp.name)
        self.env = dict(os.environ)
        self.env.update(TAG='v1.2.3', KEYSTORE_BASE64='fixture-only', MONIKA_KEYSTORE_PASSWORD='fixture-only',
                        MONIKA_KEY_ALIAS='fixture-only', MONIKA_KEY_PASSWORD='fixture-only',
                        RUNNER_TEMP=str(self.cwd), ANDROID_HOME=str(self.cwd / 'sdk'))

    def run_guard(self, step):
        return subprocess.run(['bash', '-c', block(step)], cwd=self.cwd, env=self.env,
                              text=True, encoding='utf-8', capture_output=True)

    def git(self, *args):
        return subprocess.run(['git', *args], cwd=self.cwd, text=True, encoding='utf-8',
                              check=True, capture_output=True)

    def repo(self):
        self.git('init'); self.git('config', 'user.name', 'Fixture'); self.git('config', 'user.email', 'fixture@example.test')
        self.git('commit', '--allow-empty', '-m', 'fixture'); self.git('tag', 'v1.2.3')
        self.env['SELECTED_SHA'] = self.git('rev-parse', 'HEAD').stdout.strip()

    def test_tag_moved_after_ci_cannot_replace_selected_sha(self):
        self.repo()
        self.git('commit', '--allow-empty', '-m', 'unverified replacement')
        self.git('tag', '-f', 'v1.2.3')  # Isolated fake repo, not a GitHub tag.
        self.assertNotEqual(self.run_guard('release_guard').returncode, 0)

    def test_missing_signing_fields_stop_before_tag_creation(self):
        for key in ('KEYSTORE_BASE64', 'MONIKA_KEYSTORE_PASSWORD', 'MONIKA_KEY_ALIAS', 'MONIKA_KEY_PASSWORD'):
            old = self.env.pop(key)
            result = self.run_guard('before_tag_signing_guard')
            self.env[key] = old
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn('fixture-only', result.stdout + result.stderr)

    def test_missing_each_signing_field_stops_dispatch_and_push(self):
        for event in ('workflow_dispatch', 'push'):
            for key in ('KEYSTORE_BASE64', 'MONIKA_KEYSTORE_PASSWORD', 'MONIKA_KEY_ALIAS', 'MONIKA_KEY_PASSWORD'):
                self.env['GITHUB_EVENT_NAME'] = event
                old = self.env.pop(key)
                result = self.run_guard('release_guard')
                self.env[key] = old
                self.assertNotEqual(result.returncode, 0)
                self.assertIn('Thiếu cấu hình ký', result.stdout)
                self.assertNotIn('fixture-only', result.stdout + result.stderr)

    def test_tag_must_exist_and_match_head(self):
        self.repo()
        self.assertEqual(self.run_guard('release_guard').returncode, 0)
        self.git('commit', '--allow-empty', '-m', 'wrong-head')
        self.assertNotEqual(self.run_guard('release_guard').returncode, 0)
        self.env['TAG'] = 'v9.9.9'
        self.assertNotEqual(self.run_guard('release_guard').returncode, 0)
        self.env['TAG'] = 'main; echo bad'
        self.assertNotEqual(self.run_guard('release_guard').returncode, 0)

    def signer(self, output, exit_code=0, verify_code=0):
        signer = self.cwd / 'sdk/build-tools/35.0.0/apksigner'
        signer.parent.mkdir(parents=True, exist_ok=True)
        signer.write_text('#!/bin/sh\nprintf "%s\\n" "$SIM_CERT"\nexit '+str(exit_code)+'\n')
        signer.chmod(0o755)
        self.env['SIM_CERT'] = output
        # APK giả không có khối chữ ký thật: thay verify-apk-cert.py bằng bản giả trả mã theo ca thử.
        stub = self.cwd / 'scripts/verify-apk-cert.py'
        stub.parent.mkdir(parents=True, exist_ok=True)
        stub.write_text('import sys\nsys.exit('+str(verify_code)+')\n')
        (self.cwd / 'AowVN-Monika-v1.2.3.apk').write_bytes(b'fixture APK, not Android')
        (self.cwd / 'mapping-v1.2.3.txt').write_text('fixture mapping')

    def test_debug_certificate_stops_before_notes(self):
        self.signer('Signer #1 certificate DN: CN=Android Debug, O=Android\nSigner #1 certificate SHA-256 digest: fake')
        self.assertNotEqual(self.run_guard('apk_guard').returncode, 0)
        self.assertFalse((self.cwd / 'release-notes-v1.2.3.md').exists())

    def test_unsigned_or_unreadable_certificate_stops(self):
        for code, verify in ((0, 1), (1, 0), (1, 1)):
            self.signer('unreadable fixture', code, verify)
            result = self.run_guard('apk_guard')
            self.assertNotEqual(result.returncode, 0)
            self.assertIn('unreadable fixture', result.stdout)

    def test_notes_contain_both_real_file_hashes(self):
        self.signer('Signer #1 certificate DN: CN=Fixture\nSigner #1 certificate SHA-256 digest: fake')
        self.assertEqual(self.run_guard('apk_guard').returncode, 0)
        notes = (self.cwd / 'release-notes-v1.2.3.md').read_text(encoding='utf-8')
        # `sha256sum` của Git for Windows in dấu `*` (chế độ nhị phân) ở vị trí dấu cách thứ nhất;
        # chuẩn hoá đúng ký tự đó rồi vẫn so khớp nguyên cặp "<sha256>  <tên tệp>".
        normalized = '\n'.join(
            line[:65] + ' ' + line[66:]
            if len(line) > 66 and line[64] == ' ' and line[65] == '*' else line
            for line in notes.splitlines())
        for name in ('AowVN-Monika-v1.2.3.apk', 'mapping-v1.2.3.txt'):
            digest = hashlib.sha256((self.cwd / name).read_bytes()).hexdigest()
            self.assertIn(f'{digest}  {name}', normalized)

    def test_workflow_checks_tag_and_guards_before_publish(self):
        self.assertIn('ref: refs/tags/${{ needs.preflight.outputs.tag }}', TEXT)
        self.assertLess(TEXT.index('id: release_guard'), TEXT.index('Giải mã khóa ký'))
        self.assertLess(TEXT.index('id: apk_guard'), TEXT.index('softprops/action-gh-release'))
        self.assertIn('body_path: release-notes-${{ env.TAG }}.md', TEXT)
        self.assertNotIn('ký bằng khóa debug (bản thử)', TEXT)

    def test_dry_run_accepts_only_dispatch_main_exact_sha(self):
        self.repo()
        sha=self.git('rev-parse','HEAD').stdout.strip()
        self.env.update(DISPATCH_EVENT='workflow_dispatch',DISPATCH_REF='refs/heads/main',DISPATCH_SHA=sha)
        self.assertEqual(self.run_guard('dry_guard').returncode,0)
        for key,bad in [('DISPATCH_EVENT','push'),('DISPATCH_REF','refs/heads/sol/V43'),('DISPATCH_SHA','0'*40),('DISPATCH_SHA','bad; echo bad')]:
            old=self.env[key];self.env[key]=bad
            self.assertNotEqual(self.run_guard('dry_guard').returncode,0)
            self.env[key]=old

    def test_dry_run_missing_signing_field_never_prints_values(self):
        for key in ('KEYSTORE_BASE64','MONIKA_KEYSTORE_PASSWORD','MONIKA_KEY_ALIAS','MONIKA_KEY_PASSWORD'):
            old=self.env.pop(key);r=self.run_guard('dry_signing_guard');self.env[key]=old
            self.assertNotEqual(r.returncode,0)
            self.assertIn('Thiếu cấu hình ký',r.stdout)
            self.assertNotIn('fixture-only',r.stdout+r.stderr)

    def test_dry_run_has_no_publish_or_upload_path(self):
        dry=TEXT.split('  signing_dry_run:',1)[1]
        self.assertIn('permissions: {contents: read}',dry)
        for token in ['softprops/action-gh-release','actions/upload-artifact','pixeldrain','gh release','git push']:
            self.assertNotIn(token,dry)
        # Kiểm từng mảnh của `if:` (đã chuẩn hoá), không so khớp cả dòng:
        # job phát hành phải giữ điều kiện gốc VÀ có guard repo.
        create_if = job_if('create_tag')
        self.assertIn("github.event_name != 'workflow_dispatch' || inputs.dry_run != true", create_if)
        self.assertIn("github.repository == 'aowvn-10diem/aowvn-monika'", create_if)
        dry_if = job_if('signing_dry_run')
        self.assertIn("github.repository == 'aowvn-10diem/aowvn-monika'", dry_if)
        self.assertIn("github.event_name == 'workflow_dispatch'", dry_if)
        self.assertIn("inputs.dry_run == true", dry_if)
        # Vẫn phải là VÀ: guard không được nối bằng OR làm job chạy ngoài điều kiện gốc.
        self.assertNotIn('||', dry_if)
        self.assertIn('python3 scripts/verify-apk-cert.py',dry)
        self.assertLess(dry.index('id: dry_guard'),dry.index('secrets.MONIKA_KEYSTORE_BASE64'))

class ExactHeadGate(unittest.TestCase):
    def setUp(self):
        import importlib.util
        spec = importlib.util.spec_from_file_location('preflight', WORKFLOW.parents[2] / 'scripts/release-preflight.py')
        self.gate = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.gate)
        self.sha = 'a' * 40
        self.runs = [dict(id=i, name=name, head_sha=self.sha, conclusion='success')
                     for i, name in enumerate(('Build', 'Coverage', 'CodeQL (V41)'), 1)]
        self.analyze = [dict(name='analyze (' + lang + ')', conclusion='success')
                        for lang in ('java-kotlin', 'javascript-typescript')]

    def check(self, **overrides):
        args = dict(sha=self.sha, on_main=True, tag_exists=False, create=True,
                    runs=self.runs, analyze=self.analyze)
        args.update(overrides)
        return self.gate.validate(**args)

    def test_green_exact_head_allows_preflight_without_mutation(self):
        self.assertIsNone(self.check())

    def test_existing_tag_and_non_main_are_blocked(self):
        for override in (dict(tag_exists=True), dict(on_main=False), dict(sha='bad; echo x')):
            with self.assertRaises(ValueError): self.check(**override)

    def test_old_head_green_cannot_replace_selected_head(self):
        with self.assertRaises(ValueError): self.check(sha='b' * 40)

    def test_new_failed_or_cancelled_build_blocks_older_green(self):
        for state in ('failure', 'cancelled', None):
            with self.assertRaises(ValueError):
                self.check(runs=self.runs + [dict(id=9, name='Build', head_sha=self.sha, conclusion=state)])

    def test_each_required_workflow_and_analyze_are_mandatory(self):
        for missing in ('Build', 'Coverage', 'CodeQL (V41)'):
            with self.assertRaises(ValueError): self.check(runs=[r for r in self.runs if r['name'] != missing])
        for jobs in ([], self.analyze[:1], [dict(name=j['name'], conclusion='skipped') for j in self.analyze]):
            with self.assertRaises(ValueError): self.check(analyze=jobs)

    def test_only_tag_creating_and_promote_jobs_have_contents_write_and_preflight_has_no_secrets(self):
        self.assertEqual(2, TEXT.count('contents: write'))
        before = TEXT.split('  create_tag:', 1)[0]
        self.assertNotIn('secrets.', before)
        for name in ('create_tag', 'promote'):
            self.assertIn('contents: write', job_block(name))
        self.assertNotIn('secrets.', job_block('promote'))
        self.assertNotIn('secrets.', job_block('verify'))


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), ROOT / 'scripts' / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def release(tag='v0.8.20', **extra):
    url = 'https://github.com/o/r/releases/download/' + tag + '/AowVN-Monika-' + tag + '.apk'
    data = dict(tag_name=tag, draft=False, prerelease=False, assets=[
        dict(name='AowVN-Monika-' + tag + '.apk', browser_download_url=url),
        dict(name='SHA256SUMS-' + tag + '.txt'),
    ])
    data.update(extra)
    return data


GRADLE = 'versionCode = 65\n versionName = "0.8.20"\n'
CHANGELOG = '# Nhật ký\n\n## [v0.8.21](x) (Bản thử)\n> Ghi chú\n\n- **Mới:** A.\n\n## [v0.8.20](x)\n- B.\n'


class NewVersionGate(unittest.TestCase):
    """[A110] Preflight: phiên bản, CHANGELOG, khối app."""

    def setUp(self):
        self.gate = load('release-preflight')
        self.official = self.gate.official_release(release(), GRADLE)
        self.app = dict(latestVersionCode=65, latestVersionName='0.8.20', apkUrl=self.official['apk_url'])

    def check(self, **overrides):
        args = dict(name='0.8.21', code=66, changelog=CHANGELOG, app=self.app, official=self.official)
        args.update(overrides)
        self.gate.validate_version(**args)

    def blocked(self, message, **overrides):
        with self.assertRaisesRegex(ValueError, message):
            self.check(**overrides)

    def test_new_version_with_changelog_and_current_app_block_passes(self):
        self.check()

    def test_version_code_must_increase(self):
        self.blocked('versionCode', code=65)
        self.blocked('versionCode', code=64)

    def test_changelog_needs_a_non_empty_section_for_the_version(self):
        self.blocked('no section', name='0.8.22')
        self.blocked('empty', changelog='## [v0.8.21](x)\n> Chỉ có ghi chú\n\n## [v0.8.20](x)\n- B.\n')
        self.blocked('empty', changelog='## [v0.8.21](x)\n- \n')

    def test_app_block_must_match_latest_official(self):
        for key, value in (('latestVersionCode', 64), ('latestVersionName', '0.8.19'), ('apkUrl', 'https://x/y.apk')):
            self.blocked(key, app=dict(self.app, **{key: value}))

    def test_latest_must_be_an_official_release_with_its_apk(self):
        for bad in (release(prerelease=True), release(draft=True), release(assets=[])):
            with self.assertRaises(ValueError):
                self.gate.official_release(bad, GRADLE)
        with self.assertRaises(ValueError):
            self.gate.official_release(release('v0.8.19'), GRADLE)

    def test_real_repo_files_parse(self):
        name, code = self.gate.parse_gradle((ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8'))
        self.assertGreater(code, 0)
        self.assertTrue(self.gate.changelog_items((ROOT / 'docs/CHANGELOG.md').read_text(encoding='utf-8'), '0.8.20'))


class AppBlockOnPullRequest(unittest.TestCase):
    """[A110] Config không được trỏ tới bản chưa là chính thức."""

    def setUp(self):
        self.check = load('check-app-block').check
        self.app = dict(latestVersionCode=65, latestVersionName='0.8.20',
                        apkUrl=release()['assets'][0]['browser_download_url'])

    def run_check(self, found, app=None):
        return self.check(app or self.app, lambda tag: found, lambda tag: GRADLE)

    def test_official_release_passes(self):
        self.assertEqual([], self.run_check(release()))

    def test_prerelease_draft_or_missing_release_is_rejected(self):
        for found in (release(prerelease=True), release(draft=True), None):
            self.assertTrue(self.run_check(found))

    def test_wrong_code_or_url_is_rejected(self):
        self.assertTrue(self.run_check(release(), dict(self.app, latestVersionCode=66)))
        self.assertTrue(self.run_check(release(), dict(self.app, apkUrl='https://x/y.apk')))
        self.assertTrue(self.run_check(release(), dict(self.app, latestVersionName='0.8')))


class PromoteGate(unittest.TestCase):
    def setUp(self):
        self.promote = load('promote-release')

    def test_only_owner_or_listed_promoter(self):
        self.assertTrue(self.promote.actor_allowed('chu', 'chu', ''))
        self.assertTrue(self.promote.actor_allowed('Pm-Bot', 'org', 'a, @pm-bot\nb'))
        self.assertFalse(self.promote.actor_allowed('la', 'org', 'pm-bot'))
        self.assertFalse(self.promote.actor_allowed('la', 'org', None))

    def test_only_published_prerelease_with_apk_and_checksum(self):
        good = release(prerelease=True)
        self.assertIsNone(self.promote.release_problem(good, 'v0.8.20'))
        for bad in (release(), release(prerelease=True, draft=True), release('v0.8.19', prerelease=True),
                    release(prerelease=True, assets=good['assets'][:1]), release(prerelease=True, assets=good['assets'][1:])):
            self.assertIsNotNone(self.promote.release_problem(bad, 'v0.8.20'))

    def test_never_moves_latest_backwards(self):
        problem = self.promote.downgrade_problem
        self.assertIsNone(problem('v0.8.22', 'v0.8.21'))
        self.assertIsNone(problem('v0.8.10', 'v0.8.9'))
        for tag, latest in (('v0.8.21', 'v0.8.22'), ('v0.8.9', 'v0.8.10'), ('v0.8.9', 'v0.8.9'), ('v0.8.9', None)):
            self.assertIsNotNone(problem(tag, latest))

    def test_rerun_of_an_older_release_does_not_patch_anything(self):
        answers = {'/releases/tags/v0.8.21': release('v0.8.21', prerelease=True, id=1),
                   '/compare/main...v0.8.21': dict(status='behind'),
                   '/releases/latest': release('v0.8.22', id=2)}
        writes = []
        self.promote.api = lambda path: (0, json.dumps(answers[path[len('repos/o/r'):]]), '')
        self.promote.subprocess = SimpleNamespace(run=lambda *args, **kwargs: writes.append(args))
        env = dict(TAG='v0.8.21', ACTOR='o', REPO_OWNER='o', REPO='o/r', EXPECTED_SHA256='')
        with mock.patch.dict(os.environ, env), self.assertRaises(SystemExit):
            self.promote.main()
        self.assertEqual([], writes)

    def test_manual_and_automatic_promotion_share_the_same_script_and_actor_rule(self):
        manual = (ROOT / '.github/workflows/promote-release.yml').read_text(encoding='utf-8')
        auto = job_block('promote')
        for text in (manual, auto):
            self.assertIn('python3 scripts/promote-release.py', text)
            self.assertIn("github.ref == 'refs/heads/main'", text)
            self.assertIn('vars.RELEASE_PROMOTERS', text)


class VerifyBeforePromote(unittest.TestCase):
    def setUp(self):
        self.verify = (ROOT / '.github/workflows/verify-release.yml').read_text(encoding='utf-8')

    def test_published_as_prerelease_and_promoted_only_after_verify(self):
        self.assertIn('prerelease: true', job_block('create_tag'))
        self.assertIn('make_latest: false', job_block('create_tag'))
        self.assertIn('needs: [preflight, create_tag, verify, choi-thu]', job_block('promote'))
        self.assertIn('inputs.tat_tu_len != true', job_if('promote'))
        for name in ('verify', 'choi-thu', 'promote'):
            self.assertNotIn('always()', job_block(name))
            self.assertNotIn('continue-on-error', job_block(name))

    def test_play_through_gates_both_promotion_paths_on_the_published_apk(self):
        play = (ROOT / '.github/workflows/choi-thu.yml').read_text(encoding='utf-8')
        manual = (ROOT / '.github/workflows/promote-release.yml').read_text(encoding='utf-8')
        for text in (job_block('choi-thu'), manual):
            self.assertIn('uses: ./.github/workflows/choi-thu.yml', text)
            self.assertNotIn('secrets', text)
        self.assertIn('sha256: ${{ needs.create_tag.outputs.apk_sha256 }}', job_block('choi-thu'))
        self.assertIn("needs.choi-thu.result == 'success' || inputs.bo_qua_choi_thu", manual)
        for part in ('sha256sum -c', 'verify-apk-cert.py', 'api: [30, 34]', 'python3 scripts/choi-thu-bang.py'):
            self.assertIn(part, play)
        self.assertNotIn('secrets', play)
        self.assertNotIn(': write', play)

    def test_emulator_jobs_are_read_only_without_secrets(self):
        self.assertNotIn('secrets', self.verify)
        self.assertNotIn(': write', self.verify)
        self.assertNotIn('continue-on-error', self.verify)
        emulator = self.verify.split('  may-ao:', 1)[1]
        self.assertNotIn('github.token', emulator)
        for part in ('api: [30, 34]', 'sha256sum -c', 'verify-apk-cert.py', 'ci-kiem-ban-phat-hanh.sh'):
            self.assertIn(part, emulator)

    def test_only_crashes_of_the_app_fail_the_run(self):
        crashes = load('ci-logcat-crash').crashes
        mine = ['E AndroidRuntime: Process: com.aow.monika, PID: 1',
                'E AndroidRuntime: Process: com.aow.monika:game, PID: 2',
                'F DEBUG   : pid: 3, tid: 3, name: x  >>> com.aow.monika:midlet <<<',
                'E ActivityManager: ANR in com.aow.monika (com.aow.monika/.ui.MainActivity)']
        other = ['E AndroidRuntime: FATAL EXCEPTION: main',
                 'E AndroidRuntime: Process: com.google.android.gms, PID: 4',
                 'E AndroidRuntime: Process: com.aow.monika.play, PID: 5',
                 'E ActivityManager: ANR in com.android.systemui']
        self.assertEqual(mine, crashes(mine + other))

    def test_previous_release_is_the_official_one_just_below(self):
        pick = load('chon-ban-kiem').pick
        releases = [release('v0.8.21', prerelease=True), release('v0.8.20'), release('v0.8.9'), release('v0.8.19')]
        self.assertEqual(('v0.8.20', 'v0.8.19'), pick(releases))
        self.assertEqual(('v0.8.21', 'v0.8.20'), pick(releases, 'v0.8.21'))
        for tag, previous in (('v0.8.20', 'v0.8.21'), ('v0.8.9', ''), ('x', '')):
            with self.assertRaises(ValueError):
                pick(releases, tag, previous)


if __name__ == '__main__':
    unittest.main()
