/** Game thử gọi một lớp không có trong máy điện thoại: chỉ máy Java chạy được, nên Monika phải tự quay về máy Java. */
public class CanMayJava extends MauRms {
    protected void startApp() {
        if (!java.util.regex.Pattern.matches("a+", "aaa")) throw new RuntimeException();
        super.startApp();
    }
}
