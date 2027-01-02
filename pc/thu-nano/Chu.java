import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;

/** Chữ Việt ở mọi cỡ phông, để xem trình chạy có đủ dấu không. */
public class Chu extends MIDlet {
    protected void startApp() {
        Display.getDisplay(this).setCurrent(new Canvas() {
            public void showNotify() { repaint(); }
            protected void paint(Graphics g) {
                g.setColor(0xFFFFFF); g.fillRect(0, 0, getWidth(), getHeight()); g.setColor(0);
                int y = 4;
                int[] co = {Font.SIZE_SMALL, Font.SIZE_MEDIUM, Font.SIZE_LARGE};
                for (int k = 0; k < 2; k++) for (int i = 0; i < 3; i++) {
                    g.setFont(Font.getFont(Font.FACE_SYSTEM, k == 0 ? Font.STYLE_PLAIN : Font.STYLE_BOLD, co[i]));
                    String[] d = {"Việt hóa: Đường về nhà", "ổ ự ẫ ệ ỹ ằ ỡ ặ ẵ Ở Ữ"};
                    for (int j = 0; j < d.length; j++) { g.drawString(d[j], 4, y, Graphics.LEFT | Graphics.TOP); y += g.getFont().getHeight() + 2; }
                }
            }
        });
    }
    protected void pauseApp() { }
    protected void destroyApp(boolean b) { }
}
