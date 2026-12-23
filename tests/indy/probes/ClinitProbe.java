// A class whose <clinit> always fails. JVMS 5.5: the first active use must
// throw ExceptionInInitializerError, later uses NoClassDefFoundError -- the
// class must never be usable in its half-initialized state.
public class ClinitProbe {
    static class Bad {
        static int x;
        static {
            boom();
        }

        static void boom() {
            throw new RuntimeException("boom");
        }
    }

    // Deliberately larger than the L1 inliner's size limit: the point of
    // this probe is VmType initialization semantics, not inliner behavior
    // (inlined class-init guards currently lose exception-handler coverage).
    static int touchBad() {
        int sum = 0;
        for (int i = 0; i < 40; i++) {
            sum += i * 31 + i;
        }
        return Bad.x + sum - sum;
    }

    public static void main(String[] args) {
        System.out.println("CLINIT-START"); System.out.flush();
        try {
            touchBad();
            System.out.println("CLINIT-FIRST: no exception?!");
        } catch (ExceptionInInitializerError e) {
            System.out.println("CLINIT-FIRST=EIIE:" + e.getCause());
        } catch (Throwable t) {
            System.out.println("CLINIT-FIRST=OTHER:" + t);
        }
        System.out.flush();
        try {
            touchBad();
            System.out.println("CLINIT-SECOND: no exception?!");
        } catch (NoClassDefFoundError e) {
            System.out.println("CLINIT-SECOND=NCDFE");
        } catch (Throwable t) {
            System.out.println("CLINIT-SECOND=OTHER:" + t);
        }
        System.out.flush();
        System.out.println("CLINIT-DONE"); System.out.flush();
    }
}
