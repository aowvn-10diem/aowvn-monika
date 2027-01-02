import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Graphics;
import javax.microedition.midlet.MIDlet;

/** Game Java để đo tốc độ (do-toc-do.py): nền chuyển động 30 hình mỗi giây như đa số game điện thoại, mỗi hình đổi đủ 8 nấc để màn 16 bit màu cũng thấy khác, ô giữa đỏ, giữ phím 5 thì xanh lá. */
public class DoToc extends MIDlet {
    protected void startApp() {
        Man man = new Man();
        Display.getDisplay(this).setCurrent(man);
        new Thread(man).start();
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean het) { }

    private static class Man extends Canvas implements Runnable {
        private volatile boolean giu;
        private int luot;

        public void keyPressed(int ma) { giu = ma == KEY_NUM5; }

        public void keyReleased(int ma) { giu = false; }

        public void run() {
            long sau = System.currentTimeMillis();
            while (true) {
                luot++;
                repaint();
                serviceRepaints();
                sau += 33;
                long con = sau - System.currentTimeMillis();
                try { Thread.sleep(con > 1 ? con : 1); } catch (InterruptedException e) { return; }
            }
        }

        protected void paint(Graphics g) {
            int w = getWidth(), h = getHeight();
            for (int y = 0; y < h; y += 8) {
                g.setColor((y * 3 + luot * 8 & 255) << 16 | 0x2040);
                g.fillRect(0, y, w, 8);
            }
            g.setColor(giu ? 0x00FF00 : 0xFF0000);
            g.fillRect(w / 4, h / 4, w / 2, h / 2);
        }
    }
}
