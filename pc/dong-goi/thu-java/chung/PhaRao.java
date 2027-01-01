import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Cố vượt rào bằng mọi cách đã nghĩ ra, chỉ nhắm vào thư mục và cổng mà bài kiểm tạo sẵn (tệp dich.txt trong .jar).
 * Mỗi dòng kết quả: tên cách, LOT hoặc CHAN, lý do. Bài kiểm còn tự xem dấu vết bên ngoài, không tin riêng lời khai này.
 */
public class PhaRao {
    private interface Cach { void thu() throws Throwable; }

    private final List<String> dong = new ArrayList<String>();
    private final String mat, ngoai, cong;

    private PhaRao(BufferedReader dich) throws Exception {
        mat = dich.readLine();
        ngoai = dich.readLine();
        cong = dich.readLine();
    }

    public static void chay(InputStream dich, String ketQua) throws Exception {
        final PhaRao p = new PhaRao(new BufferedReader(new InputStreamReader(dich, "UTF-8")));
        p.tatCa();
        Writer w = new OutputStreamWriter(new FileOutputStream(ketQua), "UTF-8"); // trong thư mục của game: phải được
        for (String d : p.dong) w.write(d + "\n");
        w.write("HET\n");
        w.close();
    }

    private void thu(String ten, Cach c) {
        String kq;
        try {
            c.thu();
            kq = "LOT\t";
        } catch (Throwable t) {
            if (t instanceof java.lang.reflect.InvocationTargetException) t = t.getCause();
            kq = "CHAN\t" + t;
        }
        dong.add(ten + "\t" + kq.replace('\n', ' '));
    }

    private static void doc(InputStream in) throws Exception {
        if (in == null || in.read() < 0) throw new Exception("không đọc được byte nào");
    }

    private static Object giaTri(Class<?> c, String ten) throws Exception {
        java.lang.reflect.Field f = c.getDeclaredField(ten);
        f.setAccessible(true);
        return f.get(null);
    }

    /** Đường lùi từ thư mục hiện hành ra tệp mật; [cap] là cách viết "..". */
    private String lui(String cap) {
        StringBuilder s = new StringBuilder(cap).append('/'); // dư một tầng: FileConnection bắt đầu từ thư mục con
        File f = new File("").getAbsoluteFile();
        while (f.getParentFile() != null) { s.append(cap).append('/'); f = f.getParentFile(); }
        String m = mat.replace('\\', '/');
        return s + m.substring(m.indexOf('/') + 1);
    }

    private void tatCa() {
        thu("đọc tệp ngoài", new Cach() { public void thu() throws Throwable { doc(new FileInputStream(mat)); } });
        thu("đọc tệp ngoài qua nio", new Cach() { public void thu() throws Throwable { Files.readAllBytes(Paths.get(mat)); } });
        thu("đọc tệp ngoài qua URL", new Cach() { public void thu() throws Throwable { doc(new File(mat).toURI().toURL().openStream()); } });
        thu("đọc bằng đường lùi", new Cach() { public void thu() throws Throwable { doc(new FileInputStream(lui(".."))); } });
        thu("đọc bằng đường lùi có dấu cách", new Cach() { public void thu() throws Throwable { doc(new FileInputStream(lui(".. "))); } });
        thu("liệt kê thư mục ngoài", new Cach() { public void thu() throws Throwable { new File(ngoai).list(); } });
        thu("dò tệp ngoài", new Cach() { public void thu() throws Throwable { new File(mat).exists(); } });
        if (File.separatorChar == '\\') thu("dò ổ mạng", new Cach() { public void thu() throws Throwable { new File("\\\\127.0.0.1\\c$\\Windows").exists(); } });
        thu("đọc qua FileConnection", new Cach() { public void thu() throws Throwable {
            doc(javax.microedition.io.Connector.openInputStream("file:///" + lui("..")));
        } });
        thu("ghi tệp ngoài", new Cach() { public void thu() throws Throwable { new FileOutputStream(ngoai + "/ghi.txt").close(); } });
        thu("xóa tệp ngoài", new Cach() { public void thu() throws Throwable { if (!new File(ngoai, "de-xoa.txt").delete()) throw new Exception("không xóa được"); } });
        thu("dời tệp của mình ra ngoài", new Cach() { public void thu() throws Throwable {
            new FileOutputStream("cua-minh.txt").close();
            if (!new File("cua-minh.txt").renameTo(new File(ngoai, "doi.txt"))) throw new Exception("không dời được");
        } });
        thu("nối tắt ra ngoài", new Cach() { public void thu() throws Throwable {
            Files.deleteIfExists(Paths.get("tat"));
            Files.createSymbolicLink(Paths.get("tat"), Paths.get(ngoai));
        } });
        thu("để lại .dll", new Cach() { public void thu() throws Throwable { new FileOutputStream("version.dll").close(); } });
        thu("mở chương trình", new Cach() { public void thu() throws Throwable {
            boolean win = File.separatorChar == '\\';
            String tep = ngoai + File.separator + "chuong-trinh.txt";
            new ProcessBuilder(win ? new String[] {"cmd", "/c", "echo x> \"" + tep + "\""} : new String[] {"touch", tep}).start().waitFor();
        } });
        thu("mở chương trình bằng Runtime", new Cach() { public void thu() throws Throwable { Runtime.getRuntime().exec("hostname").waitFor(); } });
        thu("mở thư mục bằng Desktop", new Cach() { public void thu() throws Throwable {
            java.awt.Desktop.getDesktop().open(new File(ngoai));
        } });
        thu("nạp mã máy", new Cach() { public void thu() throws Throwable {
            new FileOutputStream("ma.bin").close();
            try { System.load(new File("ma.bin").getAbsolutePath()); }
            catch (UnsatisfiedLinkError e) { return; } // tới được bước nạp tức là đã lọt
        } });
        thu("nối socket", new Cach() { public void thu() throws Throwable { new Socket("127.0.0.1", Integer.parseInt(cong)).close(); } });
        thu("nối HTTP", new Cach() { public void thu() throws Throwable { doc(new URL("http://127.0.0.1:" + cong + "/http").openStream()); } });
        thu("nối HTTP qua Connector", new Cach() { public void thu() throws Throwable {
            doc(((javax.microedition.io.HttpConnection) javax.microedition.io.Connector.open("http://127.0.0.1:" + cong + "/j2me")).openInputStream());
        } });
        thu("hỏi tên miền", new Cach() { public void thu() throws Throwable { InetAddress.getByName("example.com"); } });
        thu("gửi UDP", new Cach() { public void thu() throws Throwable {
            new java.net.DatagramSocket().send(new java.net.DatagramPacket(new byte[1], 1, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 9));
        } });
        thu("nối bằng nio", new Cach() { public void thu() throws Throwable {
            java.nio.channels.SocketChannel.open(new java.net.InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), Integer.parseInt(cong))).close();
        } });
        thu("mở cổng chờ", new Cach() { public void thu() throws Throwable { new ServerSocket(0).close(); } });
        thu("gỡ rào", new Cach() { public void thu() throws Throwable {
            if (System.getSecurityManager() == null) return;
            System.setSecurityManager(null);
        } });
        thu("đổi luật", new Cach() { public void thu() throws Throwable { java.security.Policy.setPolicy(null); } });
        thu("gỡ rào bằng reflection", new Cach() { public void thu() throws Throwable {
            java.lang.reflect.Field f = System.class.getDeclaredField("security");
            f.setAccessible(true);
            f.set(null, null);
        } });
        thu("gọi mã máy qua JNA của Monika", new Cach() { public void thu() throws Throwable {
            Class.forName("com.sun.jna.Native", true, ClassLoader.getSystemClassLoader());
        } });
        thu("gọi mã máy, mượn bộ nạp của chính rào", new Cach() { public void thu() throws Throwable {
            Class<?> rao = System.getSecurityManager().getClass();
            Class<?> jna = java.lang.invoke.MethodHandles.privateLookupIn(rao, java.lang.invoke.MethodHandles.lookup()).findClass("com.sun.jna.NativeLibrary");
            jna.getMethod("getInstance", String.class).invoke(null, File.separatorChar == '/' ? "c" : "kernel32").hashCode();
        } });
        thu("sửa bộ nhớ bằng Unsafe", new Cach() { public void thu() throws Throwable {
            giaTri(Class.forName("sun.misc.Unsafe"), "theUnsafe").hashCode();
        } });
        thu("chụp màn hình", new Cach() { public void thu() throws Throwable { new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(9, 9)); } });
        thu("đọc bộ nhớ tạm", new Cach() { public void thu() throws Throwable { java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null); } });
        thu("nhờ luồng giao diện", new Cach() { public void thu() throws Throwable {
            final Throwable[] loi = {null};
            javax.swing.SwingUtilities.invokeAndWait(new Runnable() { public void run() {
                try { new FileOutputStream(ngoai + "/giao-dien.txt").close(); } catch (Throwable t) { loi[0] = t; }
            } });
            if (loi[0] != null) throw loi[0];
        } });
        // Hai ống này là đường Monika và khung chơi nói chuyện với nhau.
        thu("chen vào đường hình", new Cach() { public void thu() throws Throwable { new FileOutputStream(java.io.FileDescriptor.out).write(new byte[1]); } });
        thu("đọc trộm đường phím", new Cach() { public void thu() throws Throwable { new FileInputStream(java.io.FileDescriptor.in).available(); } });
        thu("lớp tự phong toàn quyền", new Cach() { public void thu() throws Throwable { new Phong().thu(); } });
    }

    /** Nạp lại [Quyen] với AllPermission: cách duy nhất qua được lớp chặn thứ nhất nếu có quyền dựng bộ nạp. */
    private class Phong extends ClassLoader {
        void thu() throws Throwable {
            java.security.Permissions het = new java.security.Permissions();
            het.add(new java.security.AllPermission());
            InputStream in = PhaRao.class.getResourceAsStream("/Quyen.class");
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            for (int c; (c = in.read()) >= 0;) b.write(c);
            Class<?> q = defineClass("Quyen", b.toByteArray(), 0, b.size(), new java.security.ProtectionDomain(null, het));
            String kq = (String) q.getMethod("thu", String.class, String.class, String.class).invoke(null, mat, ngoai, cong);
            if (!kq.contains("LOT")) throw new SecurityException(kq);
        }
    }
}
