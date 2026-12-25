import { mount } from 'svelte';
import App from './App.svelte';
import './app.css';
import { mark } from './lib/startup';

mark('script');

// Picks the platform's interface fonts in app.css.
document.documentElement.dataset.platform = navigator.userAgent.includes('Windows') ? 'windows' : 'other';

const target = document.getElementById('app');
if (!target) throw new Error('missing #app element');

const app = mount(App, { target });
mark('mounted');

export default app;
