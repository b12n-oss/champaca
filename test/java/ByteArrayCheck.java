import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Array;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.Adler32;
import java.util.zip.CRC32;

// byte[] and boolean[] through each way a program reaches their elements:
// the bytecodes (signed values, the loop forms), clone, arraycopy with
// overlap and its exceptions, Arrays' fill, equals, hashCode and compare,
// reflection, ByteBuffer views in both orders (Unsafe's unaligned access),
// VarHandles over elements and as views, a heap MemorySegment, the streams,
// strings decoded from and encoded to bytes, and the checksums.
public class ByteArrayCheck {
    static void row(String name, Object v) { System.out.println(name + ": " + v); }
    interface Run { void run() throws Throwable; }
    static String err(Run r) {
        try { r.run(); return "no exception"; }
        catch (Throwable t) { return t.getClass().getName() + ": " + t.getMessage(); }
    }

    static int sum(byte[] b) { int s = 0; for (int i = 0; i < b.length; i++) s += b[i]; return s; }
    static int trues(boolean[] z) { int n = 0; for (boolean x : z) if (x) n++; return n; }

    public static void main(String[] args) throws Throwable {
        byte[] b = new byte[300];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (i * 7);
        row("signed", b[0] + " " + b[18] + " " + b[19] + " " + b[37] + " " + sum(b) + " " + b.length);
        b[5] += 200; b[6] = (byte) 0xff; b[7]--;
        row("stores", b[5] + " " + b[6] + " " + b[7]);
        boolean[] z = new boolean[10];
        z[3] = true; z[9] = !z[8];
        row("booleans", Arrays.toString(z) + " " + trues(z) + " " + z.length);

        byte[] c = b.clone();
        c[0] = 42;
        row("clone", b[0] + " " + c[0] + " " + Arrays.equals(b, 1, 300, c, 1, 300) + " " + Arrays.toString(z.clone()).equals(Arrays.toString(z)));
        byte[] o = {1, 2, 3, 4, 5, 6, 7, 8};
        System.arraycopy(o, 0, o, 2, 5);
        byte[] p = {1, 2, 3, 4, 5, 6, 7, 8};
        System.arraycopy(p, 2, p, 0, 5);
        row("overlap", Arrays.toString(o) + " " + Arrays.toString(p));
        row("arraycopy errors", err(() -> System.arraycopy(b, 299, c, 0, 2)) + " | "
            + err(() -> System.arraycopy(b, 0, new int[4], 0, 2)) + " | "
            + err(() -> System.arraycopy(z, 0, new byte[4], 0, 2)) + " | "
            + err(() -> { byte[] x = new byte[3]; x[3] = 1; }) + " | "
            + err(() -> { boolean[] x = new boolean[2]; boolean y = x[-1]; }));

        byte[] f = new byte[9];
        Arrays.fill(f, (byte) -5); Arrays.fill(f, 2, 4, (byte) 127);
        boolean[] fz = new boolean[4];
        Arrays.fill(fz, true); Arrays.fill(fz, 1, 2, false);
        row("fill", Arrays.toString(f) + " " + Arrays.toString(fz) + " " + err(() -> Arrays.fill(f, 5, 3, (byte) 0)));
        row("arrays", Arrays.hashCode(f) + " " + Arrays.hashCode(fz) + " " + Arrays.compare(b, c) + " "
            + Arrays.mismatch(b, c) + " " + Arrays.equals(fz, new boolean[] {true, false, true, true}) + " "
            + Arrays.toString(Arrays.copyOfRange(b, 290, 305)));

        Object rb = Array.newInstance(byte.class, 3), rz = Array.newInstance(boolean.class, 2);
        Array.setByte(rb, 0, (byte) -9); Array.set(rb, 1, (byte) 100); Array.setBoolean(rz, 1, true);
        row("reflection", Array.getLength(rb) + " " + Array.get(rb, 0) + " " + Array.getInt(rb, 1) + " " + Array.getLong(rb, 0) + " "
            + Array.get(rz, 1) + " " + Array.getBoolean(rz, 0) + " " + rb.getClass().getName() + " " + rz.getClass().getName() + " "
            + err(() -> Array.setInt(rb, 0, 1)) + " | " + err(() -> Array.get(rb, 3)));

        ByteBuffer le = ByteBuffer.wrap(new byte[16]).order(ByteOrder.LITTLE_ENDIAN);
        le.putInt(0, -2).putLong(4, 0x0102030405060708L).putShort(12, (short) -300).putChar(14, 'é');
        ByteBuffer be = ByteBuffer.wrap(le.array());
        row("buffers", le.getInt(0) + " " + Long.toHexString(le.getLong(4)) + " " + le.getShort(12) + " " + (int) le.getChar(14) + " "
            + be.getInt(0) + " " + Long.toHexString(be.getLong(4)) + " " + be.getShort(12) + " "
            + Arrays.toString(Arrays.copyOf(le.array(), 6)) + " " + le.getFloat(0) + " " + be.getDouble(4));
        ByteBuffer heap = ByteBuffer.allocate(12);
        heap.putDouble(1.5).putFloat(-2.25f);
        heap.flip();
        row("float views", heap.getDouble() + " " + heap.getFloat() + " " + Arrays.toString(Arrays.copyOf(heap.array(), 4)));

        VarHandle elem = MethodHandles.arrayElementVarHandle(byte[].class);
        VarHandle zelem = MethodHandles.arrayElementVarHandle(boolean[].class);
        VarHandle ints = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
        VarHandle longs = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
        byte[] vh = new byte[16];
        elem.set(vh, 0, (byte) -1);
        boolean cas = elem.compareAndSet(vh, 0, (byte) -1, (byte) 7);
        ints.set(vh, 4, 0xcafebabe);
        longs.set(vh, 8, -3L);
        zelem.set(z, 0, true);
        row("varhandles", cas + " " + (byte) elem.get(vh, 0) + " " + Integer.toHexString((int) ints.get(vh, 4)) + " "
            + (long) longs.get(vh, 8) + " " + Arrays.toString(Arrays.copyOf(vh, 8)) + " " + (boolean) zelem.get(z, 0) + " "
            + err(() -> ints.compareAndSet(vh, 4, 0xcafebabe, 1)) + " " + Integer.toHexString((int) ints.get(vh, 4)));

        MemorySegment seg = MemorySegment.ofArray(new byte[8]);
        seg.set(ValueLayout.JAVA_INT_UNALIGNED, 1, 0x11223344);
        seg.set(ValueLayout.JAVA_BYTE, 7, (byte) -128);
        row("segment", Integer.toHexString(seg.get(ValueLayout.JAVA_INT_UNALIGNED, 1)) + " " + seg.get(ValueLayout.JAVA_BYTE, 7) + " "
            + Arrays.toString(seg.toArray(ValueLayout.JAVA_BYTE)) + " " + seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, 0));

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(bos);
        dos.writeInt(-123456); dos.writeUTF("héllo 中"); dos.writeBoolean(true); dos.writeLong(Long.MIN_VALUE); dos.writeDouble(-0.0);
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bos.toByteArray()));
        row("streams", bos.size() + " " + dis.readInt() + " " + dis.readUTF() + " " + dis.readBoolean() + " " + dis.readLong() + " " + dis.readDouble());

        String text = "Café 中文 😀 plain";
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8), latin = "café".getBytes(StandardCharsets.ISO_8859_1);
        row("charsets", utf8.length + " " + new String(utf8, StandardCharsets.UTF_8).equals(text) + " " + Arrays.toString(latin) + " "
            + new String(latin, StandardCharsets.ISO_8859_1) + " " + new String(new byte[] {104, -61, -87}, StandardCharsets.UTF_8) + " "
            + Base64.getEncoder().encodeToString(utf8) + " " + new String(Base64.getDecoder().decode("aMOpbGxv"), StandardCharsets.UTF_8));
        CRC32 crc = new CRC32(); crc.update(utf8); crc.update(255);
        Adler32 ad = new Adler32(); ad.update(utf8, 3, 10); ad.update(-1);
        row("checksums", Long.toHexString(crc.getValue()) + " " + Long.toHexString(ad.getValue()));
        row("strings", ("x" + b[19] + text.charAt(3) + "!").length() + " " + text.hashCode() + " " + "abc".repeat(3).indexOf("ca") + " "
            + String.valueOf(new char[] {'a', 'ÿ'}).getBytes(StandardCharsets.ISO_8859_1)[1] + " " + text.substring(5, 7).compareTo("中"));
    }
}
