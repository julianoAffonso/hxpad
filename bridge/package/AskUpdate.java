import br.app.hxpad.core.NetLink;
import br.app.hxpad.core.PairingCode;
import br.app.hxpad.core.RemoteUpdate;
import java.nio.file.Files;
import java.nio.file.Path;

/** The app's part in test-update.sh: PORT CODE-FILE done|refused|answers (asks for nothing). After "done" the bridge is to answer again with the same code. */
class AskUpdate {
    public static void main(String[] a) throws Exception {
        int port = Integer.parseInt(a[0]);
        PairingCode code = PairingCode.Companion.parse(Files.readString(Path.of(a[1])).trim());
        if (!a[2].equals("answers")) {
        String why = new RemoteUpdate("127.0.0.1", port, code, "test", 4000, 10000, 8000, 120000).run();
        System.out.println(why == null ? "updated" : "not updated: " + why);
        if ((why == null) != a[2].equals("done")) System.exit(1);
        }
        long end = System.currentTimeMillis() + 60000;
        while (true) {
            try {
                NetLink link = new NetLink("127.0.0.1", port, code, "test", 4000, 1000, 6000);
                Thread.sleep(500);
                link.close();
                System.out.println("it answers, with the same code");
                System.exit(0);
            } catch (Exception e) {
                if (System.currentTimeMillis() > end) { System.out.println("it does not answer: " + e); System.exit(1); }
                Thread.sleep(500);
            }
        }
    }
}
