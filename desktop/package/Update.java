import java.io.File;
import java.lang.reflect.Method;

/** What the update window's two buttons do, for the program at a place: test-update.sh runs it with the program's own jars. */
public class Update {
    public static void main(String[] a) throws Exception {
        var launcher = new File(a[0]); long pid = Long.parseLong(a[1]); String version = a[2], arch = a[3], from = a[4];
        var u = new br.app.hxpad.AppUpdater(new br.app.hxpad.platform.Application(), version, launcher, br.app.hxpad.bridge.Os.Companion.current(), arch, from);
        File made;
        try { made = u.download(p -> kotlin.Unit.INSTANCE); } catch (Exception e) { System.out.println("refused: " + e.getMessage()); System.exit(3); return; }
        for (Method m : u.getClass().getMethods()) if (m.getName().startsWith("swap")) { m.invoke(u, made, pid); System.out.println("waiting for " + pid); System.exit(0); }
        System.exit(4);
    }
}
