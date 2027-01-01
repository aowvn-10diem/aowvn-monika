import java.awt.Robot;
import java.awt.event.InputEvent;

/** Bấm chuột vào một điểm để chọn cửa sổ rồi bấm lần lượt từng phím: java BamPhim.java <x> <y> <mã phím...> */
public class BamPhim {
    public static void main(String[] args) throws Exception {
        Robot tay = new Robot();
        tay.mouseMove(Integer.parseInt(args[0]), Integer.parseInt(args[1]));
        tay.delay(200);
        tay.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        tay.delay(80);
        tay.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        tay.delay(300);
        for (int i = 2; i < args.length; i++) {
            tay.keyPress(Integer.parseInt(args[i]));
            tay.delay(80);
            tay.keyRelease(Integer.parseInt(args[i]));
            tay.delay(80);
        }
    }
}
