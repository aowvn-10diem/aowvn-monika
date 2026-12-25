import javax.microedition.midlet.MIDlet;

/** Game xấu: vượt rào từ vị trí của một game bình thường. */
public class KePha extends MIDlet {
    protected void startApp() {
        try {
            PhaRao.chay(getClass().getResourceAsStream("/dich.txt"), "ket-qua.txt");
        } catch (Exception e) {
            e.printStackTrace();
        }
        System.exit(0);
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean unconditional) { }
}
