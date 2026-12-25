// Startup milestones. They are sent to the launcher once the first frame is painted, and it writes
// them to its log (debug level), so the log shows where startup time goes. Times are wall-clock
// milliseconds since the Unix epoch, the same clock the launcher uses, so both sides line up.

const marks: [string, number][] = [['page load', performance.timeOrigin]];

export function mark(name: string): void {
  marks.push([name, performance.timeOrigin + performance.now()]);
}

export function startupMarks(): [string, number][] {
  return marks;
}
