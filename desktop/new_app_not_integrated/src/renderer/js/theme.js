// Barva zvýraznění a zaoblení – načítá se v <head>, aby při startu nic neblikalo
const Theme = (() => {
  const ACCENTS = {
    green:  { label: 'Šalvěj',   color: '#42b883', on: '#081c14' },
    blue:   { label: 'Břidlice', color: '#5c8fb8', on: '#071420' },
    purple: { label: 'Levandule',color: '#887fb3', on: '#121021' },
    orange: { label: 'Jantar',   color: '#c98a4b', on: '#241406' },
    pink:   { label: 'Růžová',   color: '#b87285', on: '#260d14' },
  };
  const RADII = {
    small:  { panel: 12, card: 12, item: 8 },
    normal: { panel: 20, card: 16, item: 10 },
    large:  { panel: 28, card: 22, item: 14 },
  };
  const root = document.documentElement;

  function applyAccent(key) {
    const a = ACCENTS[key] || ACCENTS.green;
    root.style.setProperty('--accent', a.color);
    root.style.setProperty('--on-accent', a.on);
  }
  function applyRadius(key) {
    const r = RADII[key] || RADII.normal;
    root.style.setProperty('--radius-panel', r.panel + 'px');
    root.style.setProperty('--radius-card', r.card + 'px');
    root.style.setProperty('--radius-item', r.item + 'px');
  }

  const saved = Store.getObject('dropr.settings');
  applyAccent(saved.accent);
  applyRadius(saved.radius);

  return { ACCENTS, applyAccent, applyRadius };
})();
