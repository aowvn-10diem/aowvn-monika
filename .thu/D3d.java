public class D3d {
  public static void main(String[] a) throws Exception {
    var u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); u.setAccessible(true);
    var un = (sun.misc.Unsafe) u.get(null);
    for (var f : Class.forName("org.jetbrains.skiko.GraphicsApi_jvmKt").getDeclaredFields())
      if (f.getName().contains("notSupportedAdapters")) un.putObject(un.staticFieldBase(f), un.staticFieldOffset(f), kotlin.LazyKt.lazyOf(java.util.List.of()));
    vn.aow.monika.pc.MainKt.main(a);
  }
}
