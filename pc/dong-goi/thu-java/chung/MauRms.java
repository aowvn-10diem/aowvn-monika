import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Graphics;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStore;

/** Game thử: mỗi lần mở tăng số đếm trong RMS rồi tô kín màn theo số đó. Lần hai ra màu khác tức là đọc lại được save. */
public class MauRms extends MIDlet {
    private static final int[] MAU = {0x000000, 0xF07010, 0x10B0F0};

    protected void startApp() {
        int lan = 0;
        try {
            RecordStore kho = RecordStore.openRecordStore("dem", true);
            if (kho.getNumRecords() == 0) kho.addRecord(new byte[1], 0, 1);
            byte[] dem = kho.getRecord(1);
            lan = ++dem[0];
            kho.setRecord(1, dem, 0, 1);
            kho.closeRecordStore();
        } catch (Exception e) {
            e.printStackTrace();
        }
        final int mau = MAU[lan % MAU.length];
        Display.getDisplay(this).setCurrent(new Canvas() {
            // FreeJ2ME-Plus không tự vẽ khi vừa đổi màn, trừ khi bật tùy chọn tương thích.
            public void showNotify() { repaint(); }

            protected void paint(Graphics g) {
                g.setColor(mau);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        });
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean unconditional) { }
}
