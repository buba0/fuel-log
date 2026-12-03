'use strict';

const numberFormat = new Intl.NumberFormat(document.documentElement.lang || undefined, {
  maximumFractionDigits: 2,
});

function readNumber(field) {
  if (!field || field.value.trim() === '') return NaN;
  return Number(field.value);
}

function formatVolume(value, unit) {
  if (!Number.isFinite(value)) return '—';
  return `${numberFormat.format(value)} ${unit}`.trim();
}

for (const form of document.querySelectorAll('[data-fill-form]')) {
  const car = form.querySelector('[data-fill-car]');
  const volume = form.querySelector('[data-fill-volume]');
  const price = form.querySelector('[data-fill-price]');
  const level = form.querySelector('[data-tank-level]');
  const paid = form.querySelector('[data-paid-preview]');
  const remaining = form.querySelector('[data-tank-preview]');
  const after = form.querySelector('[data-after-preview]');
  const volumeFactor = Number(form.dataset.volumeFactor) || 1;
  const priceFactor = Number(form.dataset.priceFactor) || volumeFactor;
  const unit = form.dataset.volumeUnit || 'L';
  const currencyFormat = new Intl.NumberFormat(document.documentElement.lang || undefined, {
    style: 'currency',
    currency: form.dataset.currency || 'PLN',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

  function updateEstimates() {
    const quantity = readNumber(volume);
    const unitPrice = readNumber(price);
    const amount = quantity * unitPrice * volumeFactor / priceFactor;
    if (paid) {
      paid.textContent = quantity > 0 && unitPrice >= 0 && Number.isFinite(amount)
        ? currencyFormat.format(amount)
        : '—';
    }

    const capacityLiters = Number(car?.selectedOptions[0]?.dataset.capacityLiters);
    const percent = level?.value.trim() ? readNumber(level) : 0;
    const remainingVolume = percent >= 0 && percent <= 100 && capacityLiters > 0
      ? capacityLiters * percent / (100 * volumeFactor)
      : NaN;
    if (remaining) remaining.textContent = formatVolume(remainingVolume, unit);
    if (after) after.textContent = quantity > 0 ? formatVolume(remainingVolume + quantity, unit) : '—';
  }

  for (const field of [car, volume, price, level]) {
    field?.addEventListener('input', updateEstimates);
  }
  updateEstimates();
}

for (const preset of document.querySelectorAll('[data-unit-preset]')) {
  const preferences = preset.form?.querySelectorAll('[data-unit-preference]') || [];
  preset.addEventListener('change', () => {
    if (!['metric', 'us', 'uk'].includes(preset.value)) return;
    for (const preference of preferences) {
      const nextUnit = preference.dataset[preset.value];
      if (nextUnit && Array.from(preference.options).some(option => option.value === nextUnit)) {
        preference.value = nextUnit;
      }
    }
  });
  for (const preference of preferences) {
    preference.addEventListener('change', () => { preset.value = 'custom'; });
  }
}

for (const preference of document.querySelectorAll('[data-theme-preference]')) {
  preference.addEventListener('change', () => {
    document.documentElement.dataset.theme = preference.value;
  });
}

for (const toggle of document.querySelectorAll('[data-menu-toggle]')) {
  const sidebar = toggle.closest('.sidebar');
  const menu = document.getElementById(toggle.getAttribute('aria-controls'));
  if (!menu || !sidebar?.contains(menu)) continue;

  const mobile = window.matchMedia('(max-width: 960px)');
  let expanded = false;
  function updateMenu() {
    toggle.hidden = !mobile.matches;
    menu.hidden = mobile.matches && !expanded;
    toggle.setAttribute('aria-expanded', String(!menu.hidden));
  }

  toggle.addEventListener('click', () => {
    expanded = !expanded;
    updateMenu();
  });
  mobile.addEventListener('change', updateMenu);
  updateMenu();
}

for (const button of document.querySelectorAll('[data-open-dialog]')) {
  button.addEventListener('click', (event) => {
    const dialog = document.getElementById(button.dataset.openDialog);
    if (dialog && typeof dialog.showModal === 'function') {
      event.preventDefault();
      dialog.showModal();
    }
  });
}
for (const button of document.querySelectorAll('[data-close-dialog]')) {
  button.addEventListener('click', () => button.closest('dialog')?.close());
}
// Maintenance task form: when the vehicle changes, refill the odometer with that vehicle's latest
// reading unless the user typed their own value.
for (const form of document.querySelectorAll('[data-maintenance-form]')) {
  const car = form.querySelector('[name=car_id]');
  const odometer = form.querySelector('[name=odometer]');
  const help = form.querySelector('#odometer-help');
  if (!car || !odometer) continue;
  let filled = odometer.value;
  car.addEventListener('change', () => {
    const option = car.selectedOptions[0];
    if (odometer.value === filled) {
      odometer.value = option?.dataset.reading || '';
      filled = odometer.value;
    }
    if (help) help.textContent = option?.dataset.readingHelp || form.dataset.defaultHelp || '';
  });
}
for (const form of document.querySelectorAll('[data-fill-form]')) {
  const car = form.querySelector('[data-fill-car]');
  const meter = form.querySelector('[data-metering-field]');
  function toggleMeter() {
    meter.hidden = car.selectedOptions[0]?.dataset.metering !== '1';
    meter.querySelector('input').disabled = meter.hidden;
  }
  car.addEventListener('change', toggleMeter);
  toggleMeter();
  const odometer = form.querySelector('[name=odometer]');
  const estimated = form.querySelector('[name=estimated_odometer]');
  odometer.addEventListener('input', () => { estimated.value = '0'; });
  form.querySelector('[data-predict]').addEventListener('click', () => {
    const date = form.querySelector('[name=filled_at]').value;
    const history = JSON.parse(car.selectedOptions[0]?.dataset.history || '[]').filter(r => r.date < date);
    const first = history[0], last = history.at(-1);
    if (!first || history.length < 2 || first.date === last.date) {
      form.querySelector('[data-prediction-status]').textContent = document.documentElement.lang === 'pl'
        ? 'Potrzebne są co najmniej dwa wcześniejsze tankowania z różnych dni.' : 'At least two earlier fill-ups on different days are needed.';
      return;
    }
    const daily = (last.km - first.km) / ((Date.parse(last.date) - Date.parse(first.date)) / 86400000);
    const value = (last.km + daily * ((Date.parse(date) - Date.parse(last.date)) / 86400000)) / Number(form.dataset.distanceFactor);
    odometer.value = value.toFixed(1);
    estimated.value = '1';
  });
}

/* Background network graph (shared with buba.info.pl). Decorative only:
   starts when the browser is idle, pauses in hidden tabs, stays still with
   prefers-reduced-motion, and follows the user's theme preference. */
(() => {
  const canvas = document.getElementById('net');
  if (!canvas || !canvas.getContext) return;
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const fine = window.matchMedia('(pointer: fine)').matches;
  const ctx = canvas.getContext('2d');
  const DPR = Math.min(window.devicePixelRatio || 1, 1.5);
  const LINK = 150, LINK2 = LINK * LINK;
  let width = 0, height = 0, nodes = [], packets = [], colors = {}, raf = 0, last = 0, running = false;
  const mouse = { x: -1e4, y: -1e4 };

  // Tokens use light-dark(), so resolve them through a probe element.
  const probe = document.createElement('span');
  probe.style.display = 'none';
  document.body.appendChild(probe);
  const resolve = (token) => { probe.style.color = `var(${token})`; return getComputedStyle(probe).color; };
  const readColors = () => {
    const node = resolve('--blue');
    const rgb = (node.match(/\d+(\.\d+)?/g) || [43, 75, 240]).slice(0, 3).join(',');
    const dark = getComputedStyle(document.body).backgroundColor.match(/\d+/g)?.slice(0, 3).reduce((a, b) => a + Number(b), 0) < 200;
    colors = { node, packet: resolve('--violet'), hot: resolve('--amber'), line: rgb, alpha: dark ? .22 : .15 };
    if (reduce) still();
  };

  const size = () => {
    width = window.innerWidth; height = window.innerHeight;
    canvas.width = width * DPR; canvas.height = height * DPR;
    ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
    const target = Math.max(16, Math.min(60, Math.round(width * height / 26000)));
    while (nodes.length < target) nodes.push({ x: Math.random() * width, y: Math.random() * height, vx: (Math.random() - .5) * .22, vy: (Math.random() - .5) * .22, r: Math.random() < .12 ? 2.4 : 1.3 + Math.random() });
    nodes.length = target;
    packets = packets.filter((p) => p.a < target && p.b < target);
  };

  const spawn = () => {
    const a = (Math.random() * nodes.length) | 0, A = nodes[a];
    let best = -1, bestDistance = LINK2;
    for (let j = 0; j < nodes.length; j++) {
      if (j === a) continue;
      const dx = nodes[j].x - A.x, dy = nodes[j].y - A.y, d = dx * dx + dy * dy;
      if (d < bestDistance && Math.random() < .6) { bestDistance = d; best = j; }
    }
    if (best >= 0) packets.push({ a, b: best, t: 0, s: .008 + Math.random() * .012, hot: Math.random() < .15 });
  };

  const frame = (now) => {
    raf = requestAnimationFrame(frame);
    const k = Math.min(50, now - (last || now)) / 16.7; last = now;
    ctx.clearRect(0, 0, width, height);
    for (const n of nodes) {
      n.x += n.vx * k; n.y += n.vy * k;
      if (n.x < -20) n.x = width + 20; else if (n.x > width + 20) n.x = -20;
      if (n.y < -20) n.y = height + 20; else if (n.y > height + 20) n.y = -20;
      const mx = n.x - mouse.x, my = n.y - mouse.y, md = mx * mx + my * my;
      if (md < 14000) { const f = (1 - md / 14000) * .6 * k; n.x += mx / 120 * f; n.y += my / 120 * f; }
    }
    ctx.lineWidth = 1;
    for (let i = 0; i < nodes.length; i++) {
      const a = nodes[i];
      for (let j = i + 1; j < nodes.length; j++) {
        const b = nodes[j], dx = a.x - b.x, dy = a.y - b.y, d = dx * dx + dy * dy;
        if (d > LINK2) continue;
        ctx.strokeStyle = `rgba(${colors.line},${(1 - d / LINK2) * colors.alpha})`;
        ctx.beginPath(); ctx.moveTo(a.x, a.y); ctx.lineTo(b.x, b.y); ctx.stroke();
      }
    }
    ctx.fillStyle = colors.node; ctx.globalAlpha = .5; ctx.beginPath();
    for (const n of nodes) { ctx.moveTo(n.x + n.r, n.y); ctx.arc(n.x, n.y, n.r, 0, 6.2832); }
    ctx.fill(); ctx.globalAlpha = 1;
    if (packets.length < 12 && Math.random() < .05 * k) spawn();
    for (let i = packets.length - 1; i >= 0; i--) {
      const p = packets[i], A = nodes[p.a], B = nodes[p.b];
      p.t += p.s * k;
      const dx = B.x - A.x, dy = B.y - A.y;
      if (p.t >= 1 || dx * dx + dy * dy > LINK2 * 1.3) { packets.splice(i, 1); continue; }
      ctx.fillStyle = p.hot ? colors.hot : colors.packet; ctx.shadowColor = ctx.fillStyle; ctx.shadowBlur = 8;
      ctx.beginPath(); ctx.arc(A.x + dx * p.t, A.y + dy * p.t, 2.1, 0, 6.2832); ctx.fill(); ctx.shadowBlur = 0;
    }
  };

  const start = () => { if (!running && !reduce) { running = true; last = 0; raf = requestAnimationFrame(frame); } };
  const stop = () => { running = false; cancelAnimationFrame(raf); };
  function still() { if (width) { frame(0); cancelAnimationFrame(raf); } }

  const init = () => { readColors(); size(); reduce ? still() : start(); canvas.classList.add('on'); };
  let resizeTimer;
  window.addEventListener('resize', () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(() => { size(); if (reduce) still(); }, 150); });
  document.addEventListener('visibilitychange', () => (document.hidden ? stop() : start()));
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', readColors);
  new MutationObserver(readColors).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
  if (fine) {
    window.addEventListener('pointermove', (e) => { mouse.x = e.clientX; mouse.y = e.clientY; }, { passive: true });
    document.addEventListener('pointerleave', () => { mouse.x = mouse.y = -1e4; });
  }
  (window.requestIdleCallback || ((f) => setTimeout(f, 200)))(init, { timeout: 1200 });
})();
