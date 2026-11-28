package dev.javaprojects.codingplatform;

import java.nio.file.Path;
import java.util.Comparator;

/** Natural alphanumeric filename comparator ensuring {@code test2.in} precedes {@code test10.in}. */
public final class NaturalOrderComparator implements Comparator<Path> {

  @Override
  public int compare(Path a, Path b) {
    String s1 = String.valueOf(a.getFileName());
    String s2 = String.valueOf(b.getFileName());
    int i = 0;
    int j = 0;
    while (i < s1.length() && j < s2.length()) {
      char c1 = s1.charAt(i);
      char c2 = s2.charAt(j);
      if (Character.isDigit(c1) && Character.isDigit(c2)) {
        int end1 = i;
        while (end1 < s1.length() && Character.isDigit(s1.charAt(end1))) {
          end1++;
        }
        int end2 = j;
        while (end2 < s2.length() && Character.isDigit(s2.charAt(end2))) {
          end2++;
        }
        long n1 = Long.parseLong(s1.substring(i, end1));
        long n2 = Long.parseLong(s2.substring(j, end2));
        if (n1 != n2) {
          return Long.compare(n1, n2);
        }
        int lenCmp = Integer.compare(end1 - i, end2 - j);
        if (lenCmp != 0) {
          return lenCmp;
        }
        i = end1;
        j = end2;
      } else {
        int cmp = Character.compare(c1, c2);
        if (cmp != 0) {
          return cmp;
        }
        i++;
        j++;
      }
    }
    return Integer.compare(s1.length(), s2.length());
  }
}
