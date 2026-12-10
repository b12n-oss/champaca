import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.Arrays;

// What ArraysSupport.vectorizedMismatch and StringLatin1.indexOf(byte[], int,
// byte[], int, int) answer, through their callers: Arrays.equals, mismatch and
// compare for each primitive type, whole and over ranges, at every length up
// to past a long's width (the JDK's tail cases), -0.0 and NaNs with other
// bits; String.compareTo; MemorySegment and ByteBuffer mismatch on and off
// the heap; and String.indexOf(String) from each kind of start.
public class MismatchCheck {
    static void row(String name, Object v) { System.out.println(name + ": " + v); }

    static String lengths() {
        StringBuilder sb = new StringBuilder();
        for (int n = 0; n <= 19; n++) {
            byte[] a = new byte[n], b = new byte[n];
            for (int i = 0; i < n; i++) { a[i] = (byte) (i * 7); b[i] = (byte) (i * 7); }
            sb.append(Arrays.mismatch(a, b));
            for (int at = 0; at < n; at++) {
                byte[] c = b.clone(); c[at] ^= (byte) 0x80;
                sb.append(Arrays.mismatch(a, c) == at ? "" : "!" + at);
            }
            sb.append(' ');
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        row("byte lengths", lengths());

        byte[] b1 = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}, b2 = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, -12};
        char[] c1 = "abcdefghijk".toCharArray(), c2 = "abcdefghijz".toCharArray();
        short[] s1 = {1, 2, 3, 4, 5, -6}, s2 = {1, 2, 3, 4, 5, 6};
        int[] i1 = {1, 2, 3, 4, 5}, i2 = {1, 2, 3, 4, Integer.MIN_VALUE};
        long[] j1 = {1, 2, Long.MAX_VALUE}, j2 = {1, 2, Long.MIN_VALUE};
        boolean[] z1 = {true, false, true, true, false, true, true, true, true, false}, z2 = z1.clone();
        z2[9] = true;
        row("equals", Arrays.equals(b1, b2) + " " + Arrays.equals(c1, c2) + " " + Arrays.equals(s1, s2) + " "
            + Arrays.equals(i1, i2) + " " + Arrays.equals(j1, j2) + " " + Arrays.equals(z1, z2) + " "
            + Arrays.equals(b1, b1.clone()) + " " + Arrays.equals(j1, j1.clone()));
        row("mismatch", Arrays.mismatch(b1, b2) + " " + Arrays.mismatch(c1, c2) + " " + Arrays.mismatch(s1, s2) + " "
            + Arrays.mismatch(i1, i2) + " " + Arrays.mismatch(j1, j2) + " " + Arrays.mismatch(z1, z2) + " "
            + Arrays.mismatch(b1, new byte[0]) + " " + Arrays.mismatch(c1, Arrays.copyOf(c1, 4)));
        row("compare", Arrays.compare(b1, b2) + " " + Arrays.compare(c1, c2) + " " + Arrays.compare(s1, s2) + " "
            + Arrays.compare(i1, i2) + " " + Arrays.compare(j1, j2) + " " + Arrays.compareUnsigned(b1, b2) + " "
            + Arrays.compareUnsigned(i1, i2));
        row("ranges", Arrays.mismatch(b1, 3, 12, b2, 3, 12) + " " + Arrays.mismatch(b1, 2, 9, b2, 1, 8) + " "
            + Arrays.equals(b1, 0, 11, b2, 0, 11) + " " + Arrays.equals(c1, 1, 5, c2, 1, 5) + " "
            + Arrays.mismatch(c1, 5, 11, c2, 5, 11) + " " + Arrays.mismatch(i1, 1, 5, i2, 0, 4));

        float[] f1 = {1f, 0.0f, Float.NaN, 2f}, f2 = {1f, -0.0f, Float.intBitsToFloat(0x7fc00001), 2f};
        double[] d1 = {Double.NaN, 1, 2, -0.0}, d2 = {Double.longBitsToDouble(0x7ff8000000000001L), 1, 2, 0.0};
        row("floats", Arrays.mismatch(f1, f2) + " " + Arrays.equals(f1, f2) + " " + Arrays.mismatch(d1, d2) + " "
            + Arrays.equals(d1, d2) + " " + Arrays.equals(new float[] {Float.NaN}, new float[] {Float.intBitsToFloat(0x7fc00001)})
            + " " + Arrays.compare(f1, f2) + " " + Arrays.compare(d1, d2));

        row("compareTo", "apple".compareTo("apricot") + " " + "same".compareTo("same") + " " + "ab".compareTo("abc") + " "
            + "été".compareTo("éte") + " " + "abc".compareTo("abĀ") + " "
            + "Hello".compareToIgnoreCase("hELLO") + " " + "中文".compareTo("中斈"));

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment off1 = arena.allocate(40), off2 = arena.allocate(40);
            for (int k = 0; k < 40; k++) { off1.set(ValueLayout.JAVA_BYTE, k, (byte) k); off2.set(ValueLayout.JAVA_BYTE, k, (byte) k); }
            off2.set(ValueLayout.JAVA_BYTE, 33, (byte) 99);
            MemorySegment heap = MemorySegment.ofArray(new int[] {0x03020100, 0x07060504, 0x0b0a0908});
            row("segments", off1.mismatch(off2) + " " + off1.asSlice(0, 33).mismatch(off2.asSlice(0, 33)) + " "
                + heap.mismatch(off1.asSlice(0, 12)) + " " + heap.mismatch(off1) + " "
                + MemorySegment.ofArray(b1).mismatch(MemorySegment.ofArray(b2)) + " "
                + MemorySegment.mismatch(off1, 4, 20, MemorySegment.ofArray(new long[] {0x0b0a090807060504L, 0x131211100f0e0d0cL}), 0, 16));
        }
        ByteBuffer bb1 = ByteBuffer.wrap(b1), bb2 = ByteBuffer.wrap(b2), dir = ByteBuffer.allocateDirect(12).put(b1).flip();
        row("buffers", bb1.mismatch(bb2) + " " + bb1.mismatch(dir) + " " + dir.mismatch(bb2) + " " + bb1.compareTo(bb2));

        String hay = "jar:file:/tmp/app.jar!/BOOT-INF/lib/core.jar!/org/x/Y.class";
        row("indexOf", hay.indexOf("!/") + " " + hay.indexOf("!/", 23) + " " + hay.indexOf("!/", 100) + " "
            + hay.indexOf("!/", -5) + " " + hay.indexOf("") + " " + hay.indexOf("", 70) + " " + hay.indexOf(".class") + " "
            + hay.indexOf(".classes") + " " + hay.indexOf("jar") + " " + hay.indexOf(hay) + " " + "aaab".indexOf("aab") + " "
            + "abab".indexOf("abab", 1) + " " + hay.indexOf("été") + " " + "été!".indexOf("té") + " "
            + hay.indexOf("core", 10, 45) + " " + hay.indexOf("core", 10, 38) + " " + "x".indexOf("xy"));
        StringBuilder sb = new StringBuilder(hay);
        row("builder", sb.indexOf("!/") + " " + sb.indexOf("!/", 23) + " " + sb.lastIndexOf("!/") + " " + sb.indexOf("zz"));
    }
}
