import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Array;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.stream.IntStream;

// int[] and double[] through each way a program reaches their elements:
// the bytecodes in plain code and in a loop the JIT versions, clone,
// arraycopy with overlap and its exceptions, Arrays (fill, equals, hashCode,
// compare, mismatch, sort, binarySearch, copyOf), reflection with widening,
// int and double buffers, heap memory segments, VarHandles over elements,
// permuteArguments' int[], multi-dimensional arrays, streams, BigInteger's
// int[] magnitude and code points.
public class IntDoubleArrayCheck {
    static void row(String name, Object v) { System.out.println(name + ": " + v); }
    interface Run { void run() throws Throwable; }
    static String err(Run r) {
        try { r.run(); return "no exception"; }
        catch (Throwable t) { return t.getClass().getName() + ": " + t.getMessage(); }
    }

    static long sum(int[] a) { long s = 0; for (int i = 0; i < a.length; i++) s += a[i]; return s; }
    static double sum(double[] a) { double s = 0; for (int i = 0; i < a.length; i++) s += a[i]; return s; }
    static void scale(double[] a, double k) { for (int i = 0; i < a.length; i++) a[i] *= k; }
    static void bump(int[] a) { for (int i = 0; i < a.length; i++) a[i] = a[i] * 3 + 1; }
    static int sumTo(int[] a, int n) { int s = 0; for (int i = 0; i < n; i++) s += a[i]; return s; }
    static int pick(int a, int b, int c) { return a * 100 + b * 10 + c; }

    public static void main(String[] args) throws Throwable {
        int[] a = new int[1000];
        for (int i = 0; i < a.length; i++) a[i] = i * 2147483 - 1000000000;
        row("ints", a[0] + " " + a[1] + " " + a[999] + " " + sum(a) + " " + a.length);
        a[3] = Integer.MAX_VALUE; a[3]++; a[4] = Integer.MIN_VALUE; a[4]--; a[5] = -1;
        row("int stores", a[3] + " " + a[4] + " " + a[5] + " " + (a[5] >>> 1) + " " + (long) a[5]);
        bump(a);
        row("int loop", a[0] + " " + a[999] + " " + sum(a) + " " + err(() -> sumTo(a, 1001)));

        double[] d = new double[50];
        for (int i = 0; i < d.length; i++) d[i] = i / 7.0;
        d[1] = -0.0; d[2] = Double.NaN; d[3] = Double.POSITIVE_INFINITY; d[4] = Double.MIN_VALUE; d[5] = -Double.MAX_VALUE;
        row("doubles", d[0] + " " + d[1] + " " + d[2] + " " + d[3] + " " + d[4] + " " + d[5] + " " + d[49] + " " + (1 / d[1]));
        double[] e = d.clone();
        scale(e, 2.5);
        row("double loop", e[1] + " " + e[2] + " " + e[3] + " " + e[49] + " " + sum(Arrays.copyOfRange(e, 6, 50)) + " " + d[49]);
        d[2] = Double.longBitsToDouble(0x7ff8000000000123L);
        row("nan bits", Long.toHexString(Double.doubleToRawLongBits(d[2])) + " " + Long.toHexString(Double.doubleToRawLongBits(d.clone()[2])));

        int[] c = a.clone();
        c[0] = 42;
        row("clone", a[0] + " " + c[0] + " " + Arrays.equals(a, 1, 1000, c, 1, 1000) + " " + Arrays.mismatch(a, c) + " " + Arrays.compare(a, c));
        int[] o = {1, 2, 3, 4, 5, 6, 7, 8};
        System.arraycopy(o, 0, o, 2, 5);
        double[] p = {1, 2, 3, 4, 5, 6, 7, 8};
        System.arraycopy(p, 2, p, 0, 5);
        row("overlap", Arrays.toString(o) + " " + Arrays.toString(p));
        row("arraycopy errors", err(() -> System.arraycopy(a, 999, c, 0, 2)) + " | "
            + err(() -> System.arraycopy(a, 0, new double[4], 0, 2)) + " | "
            + err(() -> System.arraycopy(d, 0, new long[4], 0, 2)) + " | "
            + err(() -> System.arraycopy(a, 0, new Object[4], 0, 2)) + " | "
            + err(() -> { int[] x = new int[3]; x[3] = 1; }) + " | "
            + err(() -> { double[] x = new double[2]; double y = x[-1]; }));

        int[] f = new int[7];
        Arrays.fill(f, -5); Arrays.fill(f, 2, 4, 77);
        double[] fd = new double[5];
        Arrays.fill(fd, 0.5); Arrays.fill(fd, 1, 3, -0.0);
        row("fill", Arrays.toString(f) + " " + Arrays.toString(fd) + " " + err(() -> Arrays.fill(f, 5, 3, 0)));
        row("arrays", Arrays.hashCode(f) + " " + Arrays.hashCode(fd) + " " + Arrays.equals(fd, new double[] {0.5, -0.0, -0.0, 0.5, 0.5}) + " "
            + Arrays.equals(new double[] {0.0}, new double[] {-0.0}) + " " + Arrays.equals(new double[] {Double.NaN}, new double[] {Double.NaN}) + " "
            + Arrays.mismatch(new double[] {1, 2, 3}, new double[] {1, 2, 4}) + " " + Arrays.compare(fd, d) + " "
            + Arrays.toString(Arrays.copyOf(f, 9)) + " " + Arrays.toString(Arrays.copyOfRange(fd, 3, 7)));
        int[] s = {5, -3, 9, 0, Integer.MIN_VALUE, 7, 7, -1};
        Arrays.sort(s);
        double[] sd = {3.5, Double.NaN, -0.0, 0.0, -2, Double.NEGATIVE_INFINITY, 1e300};
        Arrays.sort(sd);
        int[] big = new int[5000];
        for (int i = 0; i < big.length; i++) big[i] = (i * 7919) % 5003 - 2500;
        Arrays.sort(big);
        row("sort", Arrays.toString(s) + " " + Arrays.toString(sd) + " " + Arrays.binarySearch(s, 7) + " " + Arrays.binarySearch(sd, 3.5) + " "
            + big[0] + " " + big[2500] + " " + big[4999] + " " + Arrays.hashCode(big));

        Object ri = Array.newInstance(int.class, 3), rd = Array.newInstance(double.class, 2);
        Array.setInt(ri, 0, -9); Array.set(ri, 1, 100); Array.setShort(ri, 2, (short) 7);
        Array.setDouble(rd, 0, 1.25); Array.setInt(rd, 1, 3); Array.setLong(rd, 1, Array.getLong(ri, 1));
        row("reflection", Array.getLength(ri) + " " + Array.get(ri, 0) + " " + Array.getInt(ri, 1) + " " + Array.getDouble(ri, 2) + " "
            + Array.get(rd, 0) + " " + Array.getDouble(rd, 1) + " " + ri.getClass().getName() + " " + rd.getClass().getName() + " "
            + err(() -> Array.setDouble(ri, 0, 1)) + " | " + err(() -> Array.get(rd, 2)) + " | " + err(() -> Array.getInt(rd, 0)));

        IntBuffer ib = IntBuffer.wrap(new int[8]);
        ib.put(3).put(-4).put(2, 99);
        DoubleBuffer db = DoubleBuffer.wrap(new double[4]);
        db.put(1.5).put(Double.NaN);
        ByteBuffer bb = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        bb.asIntBuffer().put(new int[] {1, -2, 3});
        bb.asDoubleBuffer().position(2);
        row("buffers", Arrays.toString(ib.array()) + " " + ib.get(1) + " " + Arrays.toString(db.array()) + " "
            + Arrays.toString(Arrays.copyOf(bb.array(), 12)) + " " + bb.getInt(4) + " " + IntBuffer.wrap(new int[] {9, 8, 7}, 1, 2).slice().get(0));

        MemorySegment si = MemorySegment.ofArray(new int[] {0x11223344, -1, 7});
        MemorySegment sdg = MemorySegment.ofArray(new double[] {2.0, -0.0});
        si.set(ValueLayout.JAVA_BYTE, 8, (byte) 0x55);
        row("segments", Integer.toHexString(si.get(ValueLayout.JAVA_INT, 0)) + " " + si.get(ValueLayout.JAVA_BYTE, 0) + " "
            + si.get(ValueLayout.JAVA_SHORT_UNALIGNED, 1) + " " + si.get(ValueLayout.JAVA_INT, 8) + " " + Long.toHexString(si.get(ValueLayout.JAVA_LONG_UNALIGNED, 0)) + " "
            + sdg.get(ValueLayout.JAVA_DOUBLE, 0) + " " + Long.toHexString(sdg.get(ValueLayout.JAVA_LONG, 8)) + " "
            + Arrays.toString(si.toArray(ValueLayout.JAVA_INT)) + " " + Arrays.toString(sdg.toArray(ValueLayout.JAVA_DOUBLE)) + " "
            + MemorySegment.ofArray(new int[] {1, 2, 3}).mismatch(MemorySegment.ofArray(new int[] {1, 2, 4})));

        VarHandle iv = MethodHandles.arrayElementVarHandle(int[].class);
        VarHandle dv = MethodHandles.arrayElementVarHandle(double[].class);
        int[] vi = new int[4];
        double[] vd = new double[2];
        iv.set(vi, 0, 5);
        boolean cas = iv.compareAndSet(vi, 0, 5, 6);
        int old = (int) iv.getAndAdd(vi, 1, 10);
        iv.setVolatile(vi, 2, -7);
        dv.set(vd, 0, 1.5);
        boolean dcas = dv.compareAndSet(vd, 0, 1.5, 2.5);
        row("varhandles", cas + " " + old + " " + Arrays.toString(vi) + " " + (int) iv.getAcquire(vi, 2) + " " + dcas + " " + Arrays.toString(vd) + " "
            + err(() -> iv.set(vi, 4, 1)));

        MethodHandle mh = MethodHandles.lookup().findStatic(IntDoubleArrayCheck.class, "pick", MethodType.methodType(int.class, int.class, int.class, int.class));
        MethodHandle perm = MethodHandles.permuteArguments(mh, MethodType.methodType(int.class, int.class, int.class), new int[] {1, 0, 1});
        row("permute", (int) perm.invokeExact(3, 4));

        int[][] grid = new int[3][4];
        grid[2][3] = 9;
        double[][][] cube = (double[][][]) Array.newInstance(double.class, 2, 2, 3);
        cube[1][1][2] = -1.5;
        row("multi", Arrays.deepToString(grid) + " " + Arrays.deepToString(cube) + " " + grid[1].getClass().getName() + " " + cube[0][0].length);

        int[] st = IntStream.rangeClosed(1, 10).map(x -> x * x).toArray();
        row("streams", Arrays.toString(st) + " " + IntStream.of(st).sum() + " " + Arrays.stream(new double[] {0.1, 0.2, 0.3}).sum() + " "
            + Arrays.stream(st).filter(x -> x % 2 == 0).boxed().toList());
        BigInteger x = new BigInteger("123456789012345678901234567890");
        BigInteger y = x.multiply(x).add(BigInteger.valueOf(-17)).pow(3);
        row("bigint", y.toString(16).length() + " " + y.mod(BigInteger.valueOf(1000003)) + " " + y.bitLength() + " " + x.gcd(BigInteger.valueOf(30)) + " "
            + y.shiftRight(400).toString(36) + " " + new BigInteger(1, new byte[] {(byte) 0xff, 0, 1}).intValue());
        int[] cps = {0x48, 0x1F600, 0xe9, 0x4e2d};
        String str = new String(cps, 0, 4);
        row("code points", str + " " + str.length() + " " + Arrays.toString(str.codePoints().toArray()) + " " + Integer.toBinaryString(-5));
    }
}
