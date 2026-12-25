import { mount } from 'svelte';
import './app.css';
import Console from './Console.svelte';

document.documentElement.dataset.platform = navigator.userAgent.includes('Windows') ? 'windows' : 'other';

const target = document.getElementById('app');
if (!target) throw new Error('missing #app element');

export default mount(Console, { target });
