'use strict';
const menu = document.querySelector('.app-navigation');
if (menu) {
  const compact = window.matchMedia('(max-width: 991px)');
  const syncMenu = () => { menu.open = !compact.matches; };
  syncMenu(); compact.addEventListener('change', syncMenu);
  const candidates = [...menu.querySelectorAll('a')].filter(a => !a.hash && (a.pathname === location.pathname || (a.pathname !== '/' && location.pathname.startsWith(a.pathname + '/'))));
  const longest = Math.max(0, ...candidates.map(a => a.pathname.length));
  candidates.filter(a => a.pathname.length === longest).forEach(a => a.setAttribute('aria-current', 'page'));
}
document.querySelectorAll('table.table').forEach(table => {
  if (!table.parentElement.classList.contains('table-responsive')) {
    const region = document.createElement('div'); region.className = 'table-responsive';
    region.setAttribute('role', 'region'); region.setAttribute('aria-label', 'Scrollable data table'); region.tabIndex = 0;
    table.before(region); region.append(table);
  }
});
const badgeClasses = new Map([
  ['Draft',''], ['Submitted','info'], ['Pending Department Head','info'], ['Pending Approving Authority','info'],
  ['Returned for correction','warning'], ['Returned','warning'], ['Head Recommended','success'], ['Recommended','success'],
  ['Head Not Recommended','warning'], ['Not recommended','warning'], ['Approved','success'], ['Disapproved','danger'],
  ['Pending HR Certification','info'], ['HR Review','info'], ['Finalized','success'], ['PENDING','warning'], ['ACCEPTED','success'], ['REJECTED','danger']
]);
document.querySelectorAll('td, [data-status]').forEach(cell => {
  const value = cell.textContent.trim();
  if (cell.children.length || !badgeClasses.has(value)) return;
  const badge = document.createElement('span'); badge.className = 'status-badge' + (badgeClasses.get(value) ? ' status-' + badgeClasses.get(value) : '');
  badge.textContent = ['PENDING','ACCEPTED','REJECTED'].includes(value) ? 'Document ' + value.toLowerCase() : value;
  cell.textContent = ''; cell.append(badge);
});
document.querySelectorAll('input[required],select[required],textarea[required]').forEach(input => {
  const label = [...document.querySelectorAll('label')].find(l => l.htmlFor === input.id);
  if (label) { const note=document.createElement('span'); note.className='required-note'; note.textContent=' (required)'; label.append(note); }
});
const toggle = document.querySelector('[data-password-toggle]');
if (toggle) toggle.addEventListener('click', () => {
  const input = document.getElementById('password'); const show = input.type === 'password';
  input.type = show ? 'text' : 'password'; toggle.textContent = show ? 'Hide' : 'Show'; toggle.setAttribute('aria-pressed', String(show));
});
