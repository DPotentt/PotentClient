/** What is typed into the search field of the settings. Rows that don't fit hide themselves. */
class Find {
  text = $state('');
  words: string[] = $derived(this.text.toLowerCase().split(/\s+/).filter(Boolean));

  fits(...texts: (string | undefined)[]): boolean {
    const all = texts.join(' ').toLowerCase();
    return this.words.every((word) => all.includes(word));
  }
}

export const find = new Find();
