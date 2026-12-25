import { errorMessage } from './api';

export type LoadStatus = 'loading' | 'ready' | 'error';

/**
 * One piece of data loaded from the backend, with loading and error state. Each panel owns one,
 * so panels load independently and one failure never blocks the rest of the window.
 */
export class Loadable<T> {
  data: T | null = $state(null);
  error: string | null = $state(null);
  loading = $state(false);
  #loader: (refresh: boolean) => Promise<T>;
  #request = 0;

  constructor(loader: (refresh: boolean) => Promise<T>) {
    this.#loader = loader;
  }

  get status(): LoadStatus {
    if (this.data !== null) return 'ready';
    if (this.error !== null) return 'error';
    return 'loading';
  }

  async load(refresh = false): Promise<void> {
    const request = ++this.#request;
    this.loading = true;
    this.error = null;
    try {
      const data = await this.#loader(refresh);
      if (request === this.#request) this.data = data;
    } catch (e) {
      if (request === this.#request) this.error = errorMessage(e);
    } finally {
      if (request === this.#request) this.loading = false;
    }
  }
}
