import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Graphics;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.control.ToneControl;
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

            // CI đọc các dòng này trong nhật ký để biết phím và tay cầm có tới game không.
            public void keyPressed(int ma) { System.out.println("PHIM " + ma); }

            public void pointerPressed(int x, int y) { System.out.println("CHAM " + x + " " + y); }

            protected void paint(Graphics g) {
                g.setColor(mau);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        });
        am();
        // Có game chạy cả ván ngay trong hàm mở: phím vẫn phải tới được game.
        while (getAppProperty("Chan") != null) {
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
        }
    }

    /** Máy chủ của CI không có loa: chỉ biết được phần âm thanh có bị rào chặn hay không. */
    private static void am() {
        try {
            Manager.playTone(69, 200, 50);
            Player may = Manager.createPlayer(Manager.TONE_DEVICE_LOCATOR);
            may.realize();
            ((ToneControl) may.getControl("ToneControl")).setSequence(new byte[] {ToneControl.VERSION, 1, 69, 8});
            may.start();
            System.out.println("AM trang thai " + may.getState());
        } catch (Throwable e) {
            System.out.println("AM loi " + e);
        }
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean unconditional) { }
}
