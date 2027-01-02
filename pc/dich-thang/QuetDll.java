import java.io.File;
import java.lang.reflect.Executable;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tìm mọi lớp, hàm, ô nhớ Java mà mã C trong các tệp .dll gọi tới bằng tên (JNI), viết ra tệp khai báo cho native-image. Chạy thử app không thể
 * thấy hết: chuột lăn, bộ gõ, kéo thả tệp, đổi màn hình... mỗi thứ gọi một lớp riêng. Còn tên thì luôn nằm sẵn trong tệp .dll.
 *
 *     java QuetDll.java <tệp .json ra> <các tệp .jar, ngăn bằng dấu ;> <tệp .dll>...
 */
public class QuetDll {
    private static final Pattern TEN_LOP = Pattern.compile("\\[*L?((?:java|javax|sun|com|org|jdk|vn)(?:/[\\w$]+)+);?");

    public static void main(String[] args) throws Exception {
        List<URL> jars = new ArrayList<>();
        for (String jar : args[1].split(File.pathSeparator)) if (!jar.isEmpty()) jars.add(Path.of(jar).toUri().toURL());
        ClassLoader loader = new URLClassLoader(jars.toArray(URL[]::new), QuetDll.class.getClassLoader());
        Map<String, Set<String>> ra = new TreeMap<>();
        for (int i = 2; i < args.length; i++) {
            Set<String> chu = chuoi(Files.readAllBytes(Path.of(args[i])));
            int truoc = ra.size();
            for (String s : chu) {
                Class<?> lop = null;
                var m = TEN_LOP.matcher(s);
                if (m.matches()) lop = nap(loader, m.group(1).replace('/', '.'));
                else if (s.startsWith("Java_")) lop = lopCuaHam(loader, s);
                for (Class<?> c = lop; c != null && c != Object.class; c = c.getSuperclass()) ghi(c, chu, ra);
            }
            System.out.println(Path.of(args[i]).getFileName() + ": thêm " + (ra.size() - truoc) + " lớp");
        }
        String than = ra.entrySet().stream().map(e -> {
            String ham = e.getValue().stream().filter(x -> x.contains("parameterTypes")).collect(Collectors.joining(","));
            String o = e.getValue().stream().filter(x -> !x.contains("parameterTypes")).collect(Collectors.joining(","));
            return "{\"type\":\"" + e.getKey() + "\",\"jniAccessible\":true,\"methods\":[" + ham + "],\"fields\":[" + o + "]}";
        }).collect(Collectors.joining(",\n"));
        Files.createDirectories(Path.of(args[0]).getParent());
        Files.writeString(Path.of(args[0]), "{\"reflection\":[\n" + than + "\n]}\n");
    }

    private static void ghi(Class<?> c, Set<String> chu, Map<String, Set<String>> ra) {
        Set<String> cua = ra.computeIfAbsent(c.getName(), k -> new TreeSet<>());
        if (chu.contains("<init>")) for (var h : c.getDeclaredConstructors()) cua.add(ham("<init>", h));
        for (var h : c.getDeclaredMethods()) if (chu.contains(h.getName())) cua.add(ham(h.getName(), h));
        for (var o : c.getDeclaredFields()) if (chu.contains(o.getName())) cua.add("{\"name\":\"" + o.getName() + "\"}");
    }

    private static String ham(String ten, Executable h) {
        return "{\"name\":\"" + ten + "\",\"parameterTypes\":[" + Arrays.stream(h.getParameterTypes()).map(t -> "\"" + t.getTypeName() + "\"").collect(Collectors.joining(",")) + "]}";
    }

    private static Class<?> nap(ClassLoader loader, String ten) {
        try { return Class.forName(ten, false, loader); } catch (ClassNotFoundException | LinkageError e) { return null; }
    }

    /** Java_sun_awt_windows_WToolkit_initIDs: lớp là phần đứng trước tên hàm, mà tên hàm có thể kèm kiểu tham số phía sau. */
    private static Class<?> lopCuaHam(ClassLoader loader, String s) {
        String ten = s.substring(5).replaceFirst("__.*", "").replace("_1", "\1").replace("_00024", "$").replace('_', '.').replace('\1', '_');
        return ten.contains(".") ? nap(loader, ten.substring(0, ten.lastIndexOf('.'))) : null;
    }

    private static Set<String> chuoi(byte[] b) {
        Set<String> ra = new TreeSet<>();
        for (int dau = 0, i = 0; i <= b.length; i++) {
            if (i < b.length && b[i] > 32 && b[i] < 127) continue;
            if (i - dau >= 1 && i - dau < 200) ra.add(new String(b, dau, i - dau, StandardCharsets.US_ASCII));
            dau = i + 1;
        }
        return ra;
    }
}
