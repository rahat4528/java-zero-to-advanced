package dev.javaprojects.autoscheduler;

/** Policy governing overdue scheduled runs past their configured grace window. */
public enum MissedPolicy {
  RUN_ONCE_IMMEDIATELY,
  SKIP_TO_NEXT
}
