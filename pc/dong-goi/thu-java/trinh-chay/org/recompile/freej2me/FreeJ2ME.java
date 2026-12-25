package org.recompile.freej2me;

/** Đóng giả trình chạy đã bị game chiếm hoàn toàn: không có lớp nào của game trong ngăn xếp mà vẫn không được ra ngoài. */
public class FreeJ2ME {
    public static void main(String[] args) throws Exception {
        Class.forName("PhaRao").getMethod("chay", java.io.InputStream.class, String.class)
            .invoke(null, FreeJ2ME.class.getResourceAsStream("/dich.txt"), "ket-qua.txt");
        System.exit(0);
    }
}
