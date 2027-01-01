package javax.microedition.media;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** V212: bản Play không có mobile-ffmpeg; đường dò phải trả lỗi, không văng ra ngoài. */
public class FfmpegSupportTest {
	private final ClassLoader loader = FfmpegSupportTest.class.getClassLoader();

	@Test
	public void missingClassReturnsClassNotFound() {
		Throwable failure = FfmpegSupport.probe("com.arthenica.mobileffmpeg.KhongCo", loader);
		assertTrue(failure instanceof ClassNotFoundException);
	}

	@Test
	public void missingNativeLibraryReturnsLinkageError() {
		String name = BrokenNative.class.getName();
		Throwable first = FfmpegSupport.probe(name, loader);
		assertTrue(String.valueOf(first), first instanceof UnsatisfiedLinkError);
		// Lần sau JVM báo NoClassDefFoundError: vẫn phải bắt được.
		Throwable second = FfmpegSupport.probe(name, loader);
		assertTrue(String.valueOf(second), second instanceof NoClassDefFoundError);
	}

	@Test
	public void loadableClassReturnsNull() {
		assertNull(FfmpegSupport.probe(String.class.getName(), loader));
	}

	@Test
	public void unitTestClasspathHasNoFfmpeg() {
		// :j2me chỉ compileOnly mobile-ffmpeg, nên classpath test giống bản Play: không có FFmpeg.
		assertNotNull(FfmpegSupport.failure());
	}

	/** Giả lập mobile-ffmpeg khi APK thiếu .so: khối static ném UnsatisfiedLinkError. */
	static final class BrokenNative {
		static {
			if (true) {
				throw new UnsatisfiedLinkError("dlopen failed: library \"libmobileffmpeg_abidetect.so\" not found");
			}
		}
	}
}
