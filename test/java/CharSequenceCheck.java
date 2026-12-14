import java.nio.CharBuffer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// charAt, length and isEmpty called through CharSequence, which champaca
// does in line for a String receiver and dispatches for any other. One call
// site sees Latin-1 and UTF-16 Strings, a StringBuilder, a CharBuffer, a
// class of the test's own and null, in turns, so the String test and the
// site's cache both have to give way. An index out of range and a null
// receiver throw what the JDK throws.
public class CharSequenceCheck {
  static final class Rot implements CharSequence {   // each char shifted by one
    final String s;
    Rot(String s) { this.s = s; }
    public int length() { return s.length(); }
    public char charAt(int i) { return (char) (s.charAt(i) + 1); }
    public boolean isEmpty() { return s.length() == 0; }
    public CharSequence subSequence(int a, int b) { return s.subSequence(a, b); }
    public String toString() { return s; }
  }

  static int sum(CharSequence s) {
    int h = s.isEmpty() ? -1 : 0;
    for (int i = 0; i < s.length(); i++) h = 31 * h + s.charAt(i);
    return h;
  }

  static String at(CharSequence s, int i) {
    try { return "" + (int) s.charAt(i); }
    catch (RuntimeException e) { return e.getClass().getSimpleName() + ": " + e.getMessage(); }
  }

  public static void main(String[] args) {
    String latin = "jar:nested:/app.jar/!BOOT-INF/lib/café.jar!/";
    String wide = "λ-中😀z";
    CharSequence[] all = { latin, wide, "", new StringBuilder(latin), CharBuffer.wrap(wide),
                           new Rot(latin), new Rot(""), latin.substring(4, 10) };
    for (int round = 0; round < 3; round++) {
      StringBuilder line = new StringBuilder();
      for (CharSequence s : all) line.append(sum(s)).append(' ');
      System.out.println("sum " + line.toString().trim());
    }
    for (CharSequence s : new CharSequence[] { latin, wide, "", new StringBuilder("ab"), new Rot("ab") })
      System.out.println(s.length() + " " + s.isEmpty() + " [" + at(s, -1) + "] [" + at(s, 0) + "] ["
                         + at(s, s.length() - 1) + "] [" + at(s, s.length()) + "]");
    try { sum(null); System.out.println("no NPE"); }
    catch (NullPointerException e) { System.out.println("NPE " + (e.getMessage() != null)); }
    Matcher m = Pattern.compile("([a-z]+)\\.jar").matcher(latin);
    StringBuilder found = new StringBuilder();
    while (m.find()) found.append(m.group(1)).append(' ');
    System.out.println("regex " + found.toString().trim() + " | " + Pattern.matches("\\p{L}-\\p{L}.z", wide.replace("😀", "x")));
  }
}
