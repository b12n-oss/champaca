import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import sun.misc.Signal;
import sun.misc.SignalHandler;

// A program's own signal handlers (sun.misc.Signal): names, the signals the
// VM keeps, the previous handler each registration returns, handlers run on
// a "SIG<NAME> handler" thread for a signal the program raises, SIG_IGN, and
// a TERM handler that replaces the shutdown. Signal numbers differ between
// macOS and Linux, so none is printed.
public class SignalHandlerCheck {
    static volatile CountDownLatch latch;
    static volatile String seen;

    static String kind(SignalHandler h) {
        if (h == SignalHandler.SIG_DFL) return "SIG_DFL";
        if (h == SignalHandler.SIG_IGN) return "SIG_IGN";
        return h == null ? "null" : "a handler";
    }

    static SignalHandler recorder(String tag) {
        return sig -> {
            Thread t = Thread.currentThread();
            seen = tag + " got " + sig + " (" + sig.getName() + ") on \"" + t.getName()
                + "\" daemon=" + t.isDaemon() + " priority=" + t.getPriority();
            latch.countDown();
        };
    }

    static void raiseAndWait(Signal s) throws InterruptedException {
        latch = new CountDownLatch(1);
        seen = null;
        Signal.raise(s);
        System.out.println(latch.await(10, TimeUnit.SECONDS) ? seen : "no handler ran for " + s);
    }

    public static void main(String[] args) throws Exception {
        for (String n : new String[] {"FOO", "SIGUSR1", ""}) {
            try {
                new Signal(n);
                System.out.println(n + ": made");
            } catch (IllegalArgumentException e) {
                System.out.println("new Signal(\"" + n + "\"): " + e.getMessage());
            }
        }
        try {
            new Signal(null);
        } catch (NullPointerException e) {
            System.out.println("new Signal(null): NullPointerException");
        }

        for (String n : new String[] {"QUIT", "KILL", "STOP", "SEGV", "BUS", "FPE", "ILL"}) {
            try {
                Signal.handle(new Signal(n), SignalHandler.SIG_DFL);
                System.out.println(n + ": accepted");
            } catch (IllegalArgumentException e) {
                System.out.println(n + ": " + e.getMessage());
            }
        }

        Signal usr1 = new Signal("USR1");
        System.out.println(usr1.getName() + " " + usr1 + " equals " + usr1.equals(new Signal("USR1"))
            + " hash matches " + (usr1.hashCode() == new Signal("USR1").hashCode()));

        SignalHandler a = recorder("a");
        System.out.println("first USR1 handler replaced " + kind(Signal.handle(usr1, a)));
        raiseAndWait(usr1);
        raiseAndWait(usr1);

        SignalHandler b = recorder("b");
        System.out.println("second handler replaced a: " + (Signal.handle(usr1, b) == a));
        raiseAndWait(usr1);

        System.out.println("SIG_IGN replaced b: " + (Signal.handle(usr1, SignalHandler.SIG_IGN) == b));
        try {
            Signal.raise(usr1);
            System.out.println("raised an ignored USR1");
        } catch (IllegalArgumentException e) {
            System.out.println("raise ignored USR1: " + e.getMessage());
        }
        System.out.println("SIG_DFL replaced " + kind(Signal.handle(usr1, SignalHandler.SIG_DFL)));

        Signal winch = new Signal("WINCH");
        System.out.println("WINCH handler replaced " + kind(Signal.handle(winch, recorder("w"))));
        raiseAndWait(winch);
        Signal.handle(winch, SignalHandler.SIG_DFL);

        // the shutdown's own handler, which a program's replaces
        Signal term = new Signal("TERM");
        SignalHandler shutdown = Signal.handle(term, recorder("t"));
        System.out.println("TERM handler replaced " + kind(shutdown));
        raiseAndWait(term);
        System.out.println("put the shutdown back, replacing t: " + (kind(Signal.handle(term, shutdown))));
        System.out.println("still running after TERM");
    }
}
