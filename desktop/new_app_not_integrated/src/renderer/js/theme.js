// Barva zvýraznění a zaoblení – načítá se v <head>, aby při startu nic neblikalo
const Theme = (() => {
  const ACCENTS = {
    green:  { label: 'Zelená',   color: '#22e07a', on: '#052e16' },
    blue:   { label: 'Modrá',    color: '#4da3ff', on: '#04203f' },
    purple: { label: 'Fialová',  color: '#a78bfa', on: '#1a1040' },
    orange: { label: 'Oranžová', color: '#ff9f43', on: '#3a1c00' },
    pink:   { label: 'Růžová',   color: '#ff6ba6', on: '#3f0a22' },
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
