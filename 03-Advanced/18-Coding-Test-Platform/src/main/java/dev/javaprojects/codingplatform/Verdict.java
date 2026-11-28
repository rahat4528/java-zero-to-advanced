package dev.javaprojects.codingplatform;

/** All eight canonical judge evaluation verdicts. */
public enum Verdict {
  AC,
  WA,
  TLE,
  MLE,
  RE,
  CE,
  OLE,
  IE;

  /** True if submission failed non-CE test evaluation and counts toward ACM penalty. */
  public boolean incursPenalty() {
    return this == WA || this == TLE || this == MLE || this == RE || this == OLE;
  }
}
