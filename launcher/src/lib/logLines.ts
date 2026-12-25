export type Level = 'info' | 'warn' | 'error' | 'debug';

export interface Line {
  id: number;
  level: Level;
  /** It begins a message, instead of going on with one. */
  first: boolean;
  text: string;
}

const LEVELS: Record<string, Level> = { WARN: 'warn', ERROR: 'error', FATAL: 'error', DEBUG: 'debug', TRACE: 'debug', INFO: 'info' };

/** Split a piece of the log into lines. What follows an error, such as where it came from, belongs to it. */
export function parse(text: string, last: Line | undefined): Line[] {
  let id = last?.id ?? 0;
  let level: Level = last?.level ?? 'info';
  return text
    .replace(/\n$/, '')
    .split('\n')
    .map((line) => {
      const found = /^\[[\d:.]+\] \[.*?\/(\w+)\]/.exec(line);
      if (found) level = LEVELS[found[1]] ?? 'info';
      // Only what is indented or a cause goes on; other lines without a level come from outside the game's own log.
      const goesOn = !found && /^(\s|Caused by|\.\.\.|[\w.$]+(Exception|Error))/.test(line);
      if (!found && !goesOn) level = 'info';
      return { id: ++id, level, first: !goesOn, text: line.replace(/\r$/, '') };
    });
}
