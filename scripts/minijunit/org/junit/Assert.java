package org.junit;
import java.util.Arrays;
import java.util.Objects;
/** Subset of org.junit.Assert with the same signatures, for the local pure-JVM verification run only. */
public class Assert {
    public interface ThrowingRunnable { void run() throws Throwable; }
    private static String m(String msg) { return msg == null ? "" : msg + " "; }
    public static void fail(String msg) { throw new AssertionError(msg); }
    public static void assertTrue(boolean c) { assertTrue(null, c); }
    public static void assertTrue(String msg, boolean c) { if (!c) throw new AssertionError(m(msg) + "expected true"); }
    public static void assertFalse(boolean c) { assertFalse(null, c); }
    public static void assertFalse(String msg, boolean c) { if (c) throw new AssertionError(m(msg) + "expected false"); }
    public static void assertEquals(Object e, Object a) { assertEquals(null, e, a); }
    public static void assertEquals(String msg, Object e, Object a) {
        if (!Objects.equals(e, a)) throw new AssertionError(m(msg) + "expected:<" + e + "> but was:<" + a + ">");
    }
    public static void assertEquals(long e, long a) { assertEquals(null, e, a); }
    public static void assertEquals(String msg, long e, long a) { if (e != a) throw new AssertionError(m(msg) + "expected:<" + e + "> but was:<" + a + ">"); }
    public static void assertEquals(double e, double a, double delta) { assertEquals(null, e, a, delta); }
    public static void assertEquals(String msg, double e, double a, double delta) {
        if (Double.compare(e, a) != 0 && !(Math.abs(e - a) <= delta)) throw new AssertionError(m(msg) + "expected:<" + e + "> but was:<" + a + ">");
    }
    public static void assertEquals(float e, float a, float delta) {
        if (Float.compare(e, a) != 0 && !(Math.abs(e - a) <= delta)) throw new AssertionError("expected:<" + e + "> but was:<" + a + ">");
    }
    public static void assertNotEquals(String msg, Object u, Object a) { if (Objects.equals(u, a)) throw new AssertionError(m(msg) + "values should differ: " + a); }
    @SuppressWarnings("unchecked")
    public static <T extends Throwable> T assertThrows(String msg, Class<T> type, ThrowingRunnable r) {
        try { r.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return (T) t;
            throw new AssertionError(m(msg) + "expected " + type.getName() + " but got " + t, t);
        }
        throw new AssertionError(m(msg) + "expected " + type.getName() + " to be thrown");
    }
    public static void assertNotEquals(Object u, Object a) { if (Objects.equals(u, a)) throw new AssertionError("values should differ: " + a); }
    public static void assertNull(Object o) { assertNull(null, o); }
    public static void assertNull(String msg, Object o) { if (o != null) throw new AssertionError(m(msg) + "expected null but was:<" + o + ">"); }
    public static void assertNotNull(Object o) { assertNotNull(null, o); }
    public static void assertNotNull(String msg, Object o) { if (o == null) throw new AssertionError(m(msg) + "expected not null"); }
    public static void assertSame(Object e, Object a) { if (e != a) throw new AssertionError("expected same instance"); }
    public static void assertNotSame(Object e, Object a) { if (e == a) throw new AssertionError("expected different instances"); }
    public static void assertArrayEquals(byte[] e, byte[] a) { if (!Arrays.equals(e, a)) throw new AssertionError("arrays differ"); }
    public static void assertArrayEquals(Object[] e, Object[] a) { if (!Arrays.deepEquals(e, a)) throw new AssertionError("arrays differ"); }
    public static void assertArrayEquals(char[] e, char[] a) { if (!Arrays.equals(e, a)) throw new AssertionError("arrays differ"); }
    public static void assertArrayEquals(int[] e, int[] a) { if (!Arrays.equals(e, a)) throw new AssertionError("arrays differ"); }
    @SuppressWarnings("unchecked")
    public static <T extends Throwable> T assertThrows(Class<T> type, ThrowingRunnable r) {
        try { r.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return (T) t;
            throw new AssertionError("expected " + type.getName() + " but got " + t, t);
        }
        throw new AssertionError("expected " + type.getName() + " to be thrown");
    }
}
