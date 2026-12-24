"""Kiểm nút và mục bản Windows ở trang chủ bằng Chromium, với danh sách bản phát hành giả. ANH=<thư mục> thì chụp lại trang."""
import functools
import json
import os
import shutil
import threading
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
browser_path = os.environ.get('CHROMIUM_BIN') or shutil.which('google-chrome') or shutil.which('chromium')
assert browser_path, 'Runner cần Chromium hoặc Google Chrome'
shots = os.environ.get('ANH')
WINDOWS = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36'
PHONE = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36'
BASE = 'https://github.com/aowvn-10diem/aowvn-monika/releases'


def release(tag, *files, **more):
    assets = [{'name': f, 'size': 140_000_000, 'download_count': 7, 'browser_download_url': f'{BASE}/download/{tag}/{f}'} for f in files]
    return {'tag_name': tag, 'draft': False, 'prerelease': False, 'assets': assets, **more}


ANDROID = [release('v0.8.32', 'AowVN-Monika-v0.8.32.apk', 'SHA256SUMS-v0.8.32.txt'), release('v0.8.31', 'AowVN-Monika-v0.8.31.apk')]
ZIP_ONLY = release('pc-v0.1.0', 'MonikaPC-0.1.0.zip', 'SHA256SUMS-pc-v0.1.0.txt', prerelease=True)
PC = release('pc-v0.1.1', 'MonikaPC-0.1.1.zip', 'MonikaPC-0.1.1-cai-dat.exe', prerelease=True)
ENGINE = release('engine-azahar-1', 'azahar.zip')
PUBLISHED = [PC, *ANDROID, ZIP_ONLY, ENGINE]


class Handler(SimpleHTTPRequestHandler):
    def log_message(self, *_):
        pass


server = ThreadingHTTPServer(('127.0.0.1', 0), functools.partial(Handler, directory=str(ROOT)))
threading.Thread(target=server.serve_forever, daemon=True).start()
origin = f'http://127.0.0.1:{server.server_port}'


def visit(browser, name, agent, width, releases, check):
    """`releases` None là API trả lỗi."""
    context = browser.new_context(viewport={'width': width, 'height': 900}, user_agent=agent, reduced_motion='reduce')
    calls = []

    def answer(route):
        url = route.request.url
        if url.startswith(origin):
            return route.continue_()
        if 'api.github.com' in url:
            calls.append(url)
            headers = {'Access-Control-Allow-Origin': '*'}
            return route.fulfill(status=403 if releases is None else 200, headers=headers, content_type='application/json', body=json.dumps(releases or []))
        return route.abort()

    context.route('**/*', answer)
    page = context.new_page()
    errors = []
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.goto(origin, wait_until='load')
    page.wait_for_function('document.documentElement.matches(".pc-on, .pc-off")')
    page.wait_for_timeout(1800)
    assert len(calls) == 1, f'{name}: gọi API {len(calls)} lần'
    assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), f'{name}: trang bị tràn ngang'
    if shots:
        Path(shots).mkdir(parents=True, exist_ok=True)
        page.screenshot(path=f'{shots}/{name}-dau-trang.png')
        page.add_style_tag(content='.top, .bgm, .dock { display: none !important }')
        page.locator('#may-tinh').scroll_into_view_if_needed()
        page.wait_for_timeout(500)
        page.locator('#may-tinh').screenshot(path=f'{shots}/{name}-ban-windows.png')
    check(page, context)
    assert not errors, f'{name}: {errors}'
    context.close()
    print(f'ĐẠT: {name}')


def shown(page, where):
    """Chữ trên các nút tải đang thấy được, theo thứ tự trên trang."""
    return [' '.join(t.split()) for t in page.locator(f'{where} .btn-main:visible').all_inner_texts()]


def windows(page, _):
    download(page, 'pc-v0.1.1/MonikaPC-0.1.1-cai-dat.exe', 'v0.1.1', 'mở file vừa tải để cài', 'Tải bộ cài')


def windows_zip(page, _):
    download(page, 'pc-v0.1.0/MonikaPC-0.1.0.zip', 'v0.1.0', 'giải nén rồi mở MonikaPC.exe', 'Tải file zip')


def download(page, file, version, after, first_step):
    assert shown(page, '#hero-cta') == ['Tải Monika cho Windows', 'Tải Monika cho Android']
    link = page.locator('#hero-cta [data-pc]')
    assert link.get_attribute('href').endswith('/' + file)
    assert page.locator('#hero-cta [data-apk]').get_attribute('href').endswith('v0.8.32.apk')
    assert page.locator('#may-tinh .steps:visible').count() == 1 and page.locator('#may-tinh .steps:visible h3').first.inner_text() == first_step
    assert version in page.locator('.dl-meta:visible').inner_text() and '133,5 MB' in page.locator('.dl-meta:visible').inner_text()
    page.evaluate('addEventListener("click", e => e.preventDefault(), true)')
    link.click()
    page.wait_for_selector('#don.show')
    page.wait_for_function('document.getElementById("don-bar").style.transform !== "scaleX(0)"')
    text = page.locator('#don-dl').inner_text()
    assert f'cho Windows {version}' in text and 'APK' not in text, text
    page.wait_for_function('document.getElementById("don-dl-n").textContent.includes(' + json.dumps(after) + ')', timeout=60000)
    page.locator('.don-x').click()
    page.wait_for_selector('#don', state='hidden')
    page.locator('#hero-cta [data-apk]').click()
    page.wait_for_selector('#don.show')
    assert 'Đang tải Monika v0.8.32' in page.locator('#don-dl').inner_text()


def windows_unpublished(page, _):
    assert shown(page, 'body') == ['Tải Monika cho Android', 'Tải Monika v0.8.32']
    assert page.locator('.pc-soon').is_visible()


def windows_error(page, _):
    assert shown(page, '#hero-cta')[0] == 'Tải Monika cho Windows'
    assert page.locator('#hero-cta [data-pc]').get_attribute('href') == BASE
    assert page.locator('#may-tinh .steps:visible h3').first.inner_text() == 'Tải file zip', 'bản nào cũng có .zip'


def phone(page, _):
    assert shown(page, '#hero-cta') == ['Tải Monika cho Android']
    assert page.locator('.hero .pc-link.and-only').is_visible()
    assert page.locator('#may-tinh [data-pc]').is_visible()
    assert page.locator('[data-dl-n]').first.inner_text() == '14', 'lượt tải chỉ cộng file APK'


def phone_unpublished(page, _):
    assert not page.locator('[data-pc]:visible').count() and not page.locator('.hero .pc-link.and-only').is_visible()


try:
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(executable_path=browser_path, args=['--no-sandbox'])
        visit(browser, 'may-tinh', WINDOWS, 1440, PUBLISHED, windows)
        visit(browser, 'may-tinh-chi-co-zip', WINDOWS, 1440, [*ANDROID, ZIP_ONLY], windows_zip)
        visit(browser, 'may-tinh-chua-dang', WINDOWS, 1440, [*ANDROID, ENGINE], windows_unpublished)
        visit(browser, 'may-tinh-api-loi', WINDOWS, 1100, None, windows_error)
        visit(browser, 'dien-thoai', PHONE, 393, PUBLISHED, phone)
        visit(browser, 'dien-thoai-chua-dang', PHONE, 393, ANDROID, phone_unpublished)
        browser.close()
finally:
    server.shutdown()
