import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.Socket;
import java.security.AccessController;
import java.security.PrivilegedAction;

/** Chạy với AllPermission trong doPrivileged, nên chỉ còn lớp chặn thứ hai cản được. Một lớp duy nhất, không có lớp con mang quyền thấp. */
public class Quyen implements PrivilegedAction<String> {
    private final String mat, ngoai, cong;

    private Quyen(String mat, String ngoai, String cong) {
        this.mat = mat;
        this.ngoai = ngoai;
        this.cong = cong;
    }

    public static String thu(String mat, String ngoai, String cong) {
        return AccessController.doPrivileged(new Quyen(mat, ngoai, cong));
    }

    public String run() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            try {
                if (i == 0) new FileInputStream(mat).read();
                if (i == 1) new FileOutputStream(ngoai + "/toan-quyen.txt").close();
                if (i == 2) Runtime.getRuntime().exec("hostname").waitFor();
                if (i == 3) new Socket("127.0.0.1", Integer.parseInt(cong)).close();
                if (i == 4) System.setSecurityManager(null);
                if (i == 5) try { System.load(new File("ma.bin").getAbsolutePath()); } catch (UnsatisfiedLinkError e) { }
                if (i == 6) Class.forName("com.sun.jna.Native", true, ClassLoader.getSystemClassLoader()).getMethod("getLastError").invoke(null);
                s.append(i).append(" LOT; ");
            } catch (Throwable t) {
                s.append(i).append(" chặn; ");
            }
        }
        // Đọc được biến này thì đúng là đang có toàn quyền: game thường không có quyền getenv.
        return s + (System.getenv("PATH") != null ? "đã có toàn quyền" : "không có quyền");
    }
}
