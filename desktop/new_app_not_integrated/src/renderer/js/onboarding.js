'use strict';

// Animované uvítání a interaktivní tutoriál pro Dropr Desktop
const Onboarding = (() => {
  const DONE_KEY = 'dropr.onboarding.done';
  const STEPS_KEY = 'dropr.onboarding.steps';

  let overlay = null;
  let slides = [];
  let dots = [];
  let index = 0;
  const completedSteps = new Set(Store.getObject(STEPS_KEY)?.ids || []);

  function saveSteps() {
    Store.set(STEPS_KEY, { ids: Array.from(completedSteps) });
  }

  function updateTutorialUi() {
    if (!overlay) return;
    overlay.querySelectorAll('.ob-tut-item').forEach((btn) => {
      const id = btn.dataset.step;
      const done = completedSteps.has(id);
      btn.classList.toggle('done', done);
      const num = btn.querySelector('.ob-tut-num');
      const tag = btn.querySelector('.ob-tut-tag');
      if (num) num.textContent = done ? '✓' : btn.dataset.num;
      if (tag) tag.textContent = done ? 'Hotovo' : btn.dataset.cta;
    });
    const counter = document.getElementById('ob-tut-progress');
    if (counter) {
      counter.textContent = `${completedSteps.size} / 4 splněno`;
    }
  }

  function renderSlide() {
    slides.forEach((s, i) => s.classList.toggle('active', i === index));
    dots.forEach((d, i) => d.classList.toggle('active', i === index));
    const prevBtn = document.getElementById('ob-prev');
    const nextBtn = document.getElementById('ob-next');
    if (prevBtn) prevBtn.disabled = index === 0;
    if (nextBtn) {
      nextBtn.textContent = index === slides.length - 1 ? 'Začít používat Dropr' : 'Pokračovat';
    }
  }

  function open(startIndex = 0) {
    if (!overlay) return;
    index = Math.max(0, Math.min(slides.length - 1, startIndex));
    overlay.classList.remove('hidden');
    updateTutorialUi();
    renderSlide();
  }

  function close(markDone = true) {
    if (!overlay) return;
    if (markDone) Store.set(DONE_KEY, true);
    overlay.classList.add('hidden');
  }

  function handleTutorialAction(stepId) {
    completedSteps.add(stepId);
    saveSteps();
    updateTutorialUi();

    if (stepId === 'copy-id') {
      const id = typeof DroprApp !== 'undefined' ? DroprApp.getState()?.info?.droprId : '';
      if (id && typeof UI !== 'undefined') {
        UI.copyText(id, 'Dropr ID zkopírováno');
      } else if (typeof UI !== 'undefined') {
        UI.toast('Dropr ID bude připraveno po startu sítě', 'ok', 2000);
      }
      return;
    }

    // Pro přechod na reálnou stránku aplikaci jemně odhalíme
    if (stepId === 'open-add' && typeof Views !== 'undefined') {
      Views.show('add');
      if (typeof UI !== 'undefined') UI.toast('Tady vidíš svůj QR kód pro párování', 'ok', 2400);
      close(false);
    } else if (stepId === 'open-share' && typeof Views !== 'undefined') {
      Views.show('share');
      if (typeof UI !== 'undefined') UI.toast('Sdílení do prohlížeče bez instalace', 'ok', 2400);
      close(false);
    } else if (stepId === 'open-settings' && typeof Views !== 'undefined') {
      Views.show('settings');
      if (typeof UI !== 'undefined') UI.toast('Tutoriál můžeš kdykoli spustit znovu z Nastavení', 'ok', 2600);
      close(false);
    }
  }

  function init() {
    overlay = document.getElementById('ob-overlay');
    if (!overlay) return;
    slides = Array.from(overlay.querySelectorAll('.ob-slide'));
    dots = Array.from(overlay.querySelectorAll('.ob-dot'));

    document.getElementById('ob-prev')?.addEventListener('click', () => {
      if (index > 0) { index -= 1; renderSlide(); }
    });
    document.getElementById('ob-next')?.addEventListener('click', () => {
      if (index < slides.length - 1) { index += 1; renderSlide(); }
      else close(true);
    });
    document.getElementById('ob-skip')?.addEventListener('click', () => close(true));
    dots.forEach((dot, i) => dot.addEventListener('click', () => { index = i; renderSlide(); }));

    overlay.querySelectorAll('.ob-tut-item').forEach((btn) => {
      btn.addEventListener('click', () => handleTutorialAction(btn.dataset.step));
    });

    document.getElementById('home-replay-tutorial')?.addEventListener('click', () => open(0));
    document.getElementById('set-replay-tutorial')?.addEventListener('click', () => open(0));

    document.addEventListener('keydown', (e) => {
      if (!overlay || overlay.classList.contains('hidden')) return;
      if (e.key === 'Escape') close(true);
      if (e.key === 'ArrowRight' && index < slides.length - 1) { index += 1; renderSlide(); }
      if (e.key === 'ArrowLeft' && index > 0) { index -= 1; renderSlide(); }
    });

    if (!Store.get(DONE_KEY)) {
      open(0);
    }
  }

  init();
  return { open, close };
})();
