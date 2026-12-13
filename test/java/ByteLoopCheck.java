import java.nio.charset.StandardCharsets;
import java.util.Arrays;

// The byte loops behind Arrays.hashCode(byte[]), String.hashCode and
// String.indexOf(int), which champaca runs four bytes a step: every length
// remainder and start offset, negative bytes (signed hashing), Latin-1
// bytes above 0x7f, and a match at every position, each checked against
// the same loop written out in Java.
public class ByteLoopCheck {
  static int bad;

  static int refHash(byte[] a, int from, int to) {
    int h = 1;
    for (int i = from; i < to; i++) h = 31 * h + a[i];
    return h;
  }

  static int refStringHash(String s) {
    int h = 0;
    for (int i = 0; i < s.length(); i++) h = 31 * h + s.charAt(i);
    return h;
  }

  static int refIndexOf(String s, int c, int from) {
    for (int i = Math.max(from, 0); i < s.length(); i++) if (s.charAt(i) == c) return i;
    return -1;
  }

  static void check(String what, int got, int want) {
    if (got != want && bad++ < 10) System.out.println("MISMATCH " + what + ": " + got + " want " + want);
  }

  public static void main(String[] args) {
    byte[] src = new byte[64];
    for (int i = 0; i < src.length; i++) src[i] = (byte) (i * 37 - 100);   // both signs
    int hashes = 0;
    for (int len = 0; len <= 40; len++)
      for (int off = 0; off <= 7; off++) {
        byte[] a = Arrays.copyOfRange(src, off, off + len);
        check("Arrays.hashCode len " + len + " off " + off, Arrays.hashCode(a), len == 0 ? 1 : refHash(a, 0, len));
        hashes++;
      }
    System.out.println("Arrays.hashCode(byte[]): " + hashes + " arrays, first " + Arrays.hashCode(src));

    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 40; i++) sb.append((char) (0xa0 + i * 3));   // Latin-1, all above 0x7f
    String latin = sb.toString();
    int strings = 0;
    for (int len = 0; len <= latin.length(); len++)
      for (int off = 0; off + len <= latin.length() && off <= 5; off++) {
        String s = new String(latin.substring(off, off + len).getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.ISO_8859_1);
        check("String.hashCode len " + len, s.hashCode(), refStringHash(s));
        strings++;
      }
    System.out.println("String.hashCode: " + strings + " strings, whole " + latin.hashCode());

    String url = "jar:nested:/tmp/app.jar/!BOOT-INF/lib/core-1.0.jar!/org/example/deep/Name$Inner.class";
    int found = 0;
    for (int i = 0; i < url.length(); i++) {
      char c = url.charAt(i);
      for (int from = 0; from <= i; from += 3) check("indexOf '" + c + "' from " + from, url.indexOf(c, from), refIndexOf(url, c, from));
      if (url.indexOf(c) == i) found++;
    }
    for (int c : new int[] {'#', '?', 0xff, 0x00, 0x1ff, 0x100 + '/'})
      for (int from = -2; from <= url.length() + 2; from++) check("indexOf " + c + " from " + from, url.indexOf(c, from), refIndexOf(url, c, from));
    for (int i = 0; i < latin.length(); i++) check("indexOf latin " + i, latin.indexOf(latin.charAt(i)), refIndexOf(latin, latin.charAt(i), 0));
    System.out.println("indexOf: " + found + " first occurrences in " + url.length() + " chars, '#' " + url.indexOf('#') + ", '$' " + url.indexOf('$'));

    System.out.println(bad == 0 ? "all match" : bad + " mismatches");
  }
}
