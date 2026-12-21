// 10.0: tela do tacografo digital (disco de 24 h, totais do dia, linha do tempo, viagens e ultimos dias).
// Mesma tela na central (central/tacografo.html) e no celular (aba Painel > Tacografo).
// TachoView.mount(el, { big, src }) — src = { days() -> [resumo], day(d) -> {sum, trace, rpm}, live() -> {on, v, rpm, state} | null, today }
// Resumo do dia (Tacho.java): {d, drive, stop, dist, max, avg, over, first, last, cont, rest, trips}
// trace = [[minutoInicial, "hex"]...] (2 hex por minuto = velocidade maxima daquele minuto)
(function () {
  const css = `
.tg-chips{display:flex;gap:8px;overflow-x:auto;padding:2px 0 6px;scrollbar-width:none}
.tg-chips::-webkit-scrollbar{display:none}
.tg-chip{flex:0 0 auto;background:var(--card);color:var(--text);border:0;border-radius:999px;padding:10px 16px;font-size:15px}
.tg-chip.on{background:var(--accent);color:#04121f;font-weight:700}
.tg-live{display:flex;align-items:center;gap:12px;background:var(--card);border-radius:16px;padding:12px 16px;margin-top:10px;font-size:17px}
.tg-live b{font-size:26px;font-variant-numeric:tabular-nums}
.tg-live .tx{flex:1}.tg-live .s{font-size:13px;color:var(--muted);margin-top:2px}
.tg-dot{width:12px;height:12px;border-radius:50%;flex:0 0 auto}
.tg-warn{background:#2e2310;border:1px solid var(--warn);color:#ffd27a;border-radius:14px;padding:12px 14px;margin-top:10px;font-size:16px}
.tg-disc{display:flex;justify-content:center;margin-top:12px}
.tg-disc canvas{max-width:100%}
.tg-kpi{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:12px}
.tg-k{background:var(--card);border-radius:16px;padding:12px 12px 10px;min-width:0}
.tg-k .n{font-size:13px;color:var(--muted);display:flex;align-items:center;gap:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.tg-k .v{font-size:26px;font-weight:700;margin-top:4px;font-variant-numeric:tabular-nums;white-space:nowrap}
.tg-k .v small{font-size:14px;color:var(--muted);font-weight:400;margin-left:3px}
.tg-sq{width:10px;height:10px;border-radius:3px;flex:0 0 auto}
.tg-h{font-size:13px;letter-spacing:.08em;text-transform:uppercase;color:var(--accent);margin:20px 4px 8px;display:flex;justify-content:space-between}
.tg-h span{color:var(--muted);letter-spacing:0;text-transform:none}
.tg-box{background:var(--card);border-radius:16px;padding:12px}
.tg-box canvas{width:100%;display:block}
.tg-list{background:var(--card);border-radius:16px;overflow:hidden}
.tg-row{display:flex;align-items:center;gap:12px;padding:12px 14px;border-top:1px solid var(--line)}
.tg-row:first-child{border-top:0}
.tg-row .tx{flex:1;min-width:0}.tg-row .t{font-size:17px;font-variant-numeric:tabular-nums}.tg-row .s{font-size:13px;color:var(--muted);margin-top:2px}
.tg-row .v{font-size:16px;font-variant-numeric:tabular-nums;text-align:right}
.tg-row.sel{background:var(--card2)}
.tg-rest{font-size:13px;color:var(--muted);padding:6px 14px 6px 40px;border-top:1px solid var(--line);background:#0f151c}
.tg-empty{color:var(--muted);text-align:center;padding:22px 10px;font-size:16px;line-height:1.4}
.tg-legend{display:flex;gap:14px;justify-content:center;font-size:13px;color:var(--muted);margin-top:8px}
.tg-legend span{display:flex;align-items:center;gap:6px}
.tg-small .tg-k,.tg-small .tg-box,.tg-small .tg-list,.tg-small .tg-live,.tg-small .tg-chip:not(.on){background:var(--card2)}
.tg-small .tg-k{padding:10px 10px 8px}.tg-small .tg-k .n{font-size:12px;white-space:normal}.tg-small .tg-k .v{font-size:22px}
.tg-small .tg-kpi{gap:8px}.tg-small .tg-legend{gap:10px;font-size:12px}
.tg-small .tg-row .s{font-size:12px}
.tg-hm{font-size:21px}.tg-small .tg-hm{font-size:15px}
`;
  const C = { drive: '#2bd47d', stop: '#ffb020', off: '#3a4656', speed: '#3da5ff', rpm: '#ff7a59', over: '#ff4d4f' };
  const pad = n => String(n).padStart(2, '0');
  const hm = m => m < 0 ? '--:--' : pad(Math.floor(m / 60) % 24) + ':' + pad(m % 60);
  const dur = s => { s = Math.round(s / 60); const h = Math.floor(s / 60), m = s % 60; return h ? `${h}h${pad(m)}` : `${m} min`; };
  const durV = s => { s = Math.round(s / 60); const h = Math.floor(s / 60), m = s % 60; return h ? `${h}<small>h</small>${pad(m)}` : `${m}<small>min</small>`; };
  const km = v => (Math.round(v * 10) / 10).toLocaleString('pt-BR', { maximumFractionDigits: v >= 100 ? 0 : 1 });
  const WD = ['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sáb'];
  const dt = d => { const [y, m, dd] = d.split('-').map(Number); return new Date(y, m - 1, dd); };
  function dayName(d, today) {
    if (d === today) return 'Hoje';
    const t = dt(today); t.setDate(t.getDate() - 1);
    const y = `${t.getFullYear()}-${pad(t.getMonth() + 1)}-${pad(t.getDate())}`;
    if (d === y) return 'Ontem';
    const x = dt(d);
    return `${WD[x.getDay()]} ${pad(x.getDate())}/${pad(x.getMonth() + 1)}`;
  }
  /** trace -> Float32Array(1440) com NaN onde o carro estava desligado. */
  function minutes(trace) {
    const a = new Float32Array(1440).fill(NaN);
    for (const [st, hex] of trace || []) for (let i = 0; i * 2 < hex.length; i++) {
      const m = st + i; if (m < 1440) a[m] = parseInt(hex.substr(i * 2, 2), 16);
    }
    return a;
  }

  function mount(root, opts) {
    if (!document.getElementById('tg-css')) { const s = document.createElement('style'); s.id = 'tg-css'; s.textContent = css; document.head.appendChild(s); }
    const src = opts.src, big = !!opts.big;
    let sel = src.today, selTrip = -1;
    root.classList.toggle('tg-small', !big);
    root.innerHTML = `<div class="tg-chips"></div><div class="tg-livebox"></div><div class="tg-disc"><canvas></canvas></div>
      <div class="tg-legend"><span><i class="tg-sq" style="background:${C.drive}"></i>Dirigindo</span><span><i class="tg-sq" style="background:${C.stop}"></i>Parado ligado</span><span><i class="tg-sq" style="background:${C.off}"></i>Desligado</span></div>
      <div class="tg-kpi"></div>
      <div class="tg-h">Linha do tempo<span class="tg-span"></span></div><div class="tg-box"><canvas class="tg-line"></canvas></div>
      <div class="tg-h">Viagens<span class="tg-tc"></span></div><div class="tg-list tg-trips"></div>
      <div class="tg-h">Últimos dias<span>toque para ver o dia</span></div><div class="tg-box"><canvas class="tg-bars"></canvas></div><div class="tg-list tg-days" style="margin-top:10px"></div>`;
    const q = s => root.querySelector(s);

    function render() {
      const days = src.days() || [];
      const today = src.today;
      if (!days.some(d => d.d === sel)) sel = days.length ? (days.some(d => d.d === today) ? today : days[0].d) : today;
      const data = src.day(sel) || {};
      const S = data.sum || { drive: 0, stop: 0, dist: 0, max: 0, avg: 0, over: 0, first: -1, last: -1, cont: 0, rest: 0, trips: [] };
      const M = minutes(data.trace), R = data.rpm ? minutes(data.rpm) : null;
      // dias
      q('.tg-chips').innerHTML = (days.length ? days : [{ d: today }]).slice(0, 14).map(d => `<button class="tg-chip ${d.d === sel ? 'on' : ''}" data-d="${d.d}">${dayName(d.d, today)}</button>`).join('');
      q('.tg-chips').querySelectorAll('[data-d]').forEach(b => b.onclick = () => { sel = b.dataset.d; selTrip = -1; render(); });
      // agora
      const L = sel === today ? src.live && src.live() : null;
      const trips = S.trips || [];
      let html = '';
      if (L) {
        const st = L.state, last = trips[trips.length - 1];
        const nowM = new Date().getHours() * 60 + new Date().getMinutes();
        const cont = last && st === 'drive' && nowM - last.b < 3 ? last.drive : 0;
        html = `<div class="tg-live"><span class="tg-dot" style="background:${st === 'drive' ? C.drive : st === 'stop' ? C.stop : C.off}"></span>
          <div class="tx"><div>${st === 'drive' ? 'Dirigindo' : st === 'stop' ? 'Parado com o carro ligado' : 'Carro desligado · descanso'}</div>
          <div class="s">${L.on ? 'Gravando agora' : 'Volta a gravar quando o carro ligar'}${cont ? ' · ' + dur(cont) + ' sem pausa' : ''}</div></div>
          ${L.on ? `<b>${L.v}<small style="font-size:14px;color:var(--muted);font-weight:400"> km/h</small></b>${L.rpm != null ? `<span style="color:var(--muted);font-size:15px">${L.rpm.toLocaleString('pt-BR')} rpm</span>` : ''}` : ''}</div>`;
        if (cont >= 2 * 3600) html += `<div class="tg-warn">☕ ${dur(cont)} dirigindo sem pausa. Que tal parar 15 minutos?</div>`;
      }
      q('.tg-livebox').innerHTML = html;
      // totais
      const K = (c, n, v) => `<div class="tg-k"><div class="n">${c ? `<i class="tg-sq" style="background:${c}"></i>` : ''}${n}</div><div class="v">${v}</div></div>`;
      q('.tg-kpi').innerHTML = K(C.drive, 'Dirigindo', durV(S.drive)) + K(C.stop, 'Parado ligado', durV(S.stop)) + K(null, 'Distância', `${km(S.dist)}<small>km</small>`)
        + K(null, 'Vel. máxima', `${S.max}<small>km/h</small>`) + K(null, 'Média andando', `${S.avg}<small>km/h</small>`) + K(null, 'Maior sem pausa', durV(S.cont))
        + (S.first >= 0 ? K(null, 'Ligou / desligou', `<span class="tg-hm">${hm(S.first)} – ${hm(S.last)}</span>`) : K(null, 'Ligou / desligou', '<span style="color:var(--muted)">—</span>'))
        + K(null, 'Descanso', durV(S.rest)) + K(S.over ? C.over : null, 'Acima de 110', durV(S.over));
      disc(q('.tg-disc canvas'), M, S, sel === today, big);
      // linha do tempo: do primeiro ao ultimo minuto ligado (minimo 2 h); com viagem escolhida, so ela
      let a = 0, b = 1440;
      if (selTrip >= 0 && trips[selTrip]) { a = trips[selTrip].a - 10; b = trips[selTrip].b + 10; }
      else if (S.first >= 0) { a = S.first - 20; b = S.last + 20; }
      if (b - a < 120) { const c = (a + b) / 2; a = c - 60; b = c + 60; }
      a = Math.max(0, Math.floor(a)); b = Math.min(1440, Math.ceil(b));
      q('.tg-span').textContent = S.first >= 0 ? `${hm(a)} – ${hm(b)}${selTrip >= 0 ? ' · viagem ' + (selTrip + 1) : ''}` : '';
      line(q('.tg-line'), M, R, a, b, big);
      // viagens
      q('.tg-tc').textContent = trips.length ? `${trips.length} · pausa de 15 min separa uma da outra` : '';
      q('.tg-trips').innerHTML = trips.length ? trips.map((t, i) => (i ? `<div class="tg-rest">☕ ${dur((t.a - trips[i - 1].b) * 60)} parado</div>` : '') +
        `<div class="tg-row ${i === selTrip ? 'sel' : ''}" data-t="${i}"><span class="tg-sq" style="background:${C.drive}"></span><div class="tx"><div class="t">${hm(t.a)} – ${hm(t.b)}</div><div class="s">${dur(t.drive)} dirigindo · máx ${t.max} km/h</div></div><div class="v">${km(t.dist)} km</div></div>`).join('')
        : `<div class="tg-empty">${sel === today ? 'Nenhuma viagem hoje ainda.<br>O tacógrafo grava sozinho quando o carro anda.' : 'Nenhuma viagem neste dia.'}</div>`;
      q('.tg-trips').querySelectorAll('[data-t]').forEach(r => r.onclick = () => { selTrip = selTrip === +r.dataset.t ? -1 : +r.dataset.t; render(); });
      // ultimos dias
      bars(q('.tg-bars'), days.slice(0, 14).reverse(), sel, today, big);
      q('.tg-days').innerHTML = days.length ? days.slice(0, 30).map(d => `<div class="tg-row ${d.d === sel ? 'sel' : ''}" data-d="${d.d}"><div class="tx"><div class="t">${dayName(d.d, today)}</div>
        <div class="s">${dur(d.drive)} dirigindo · ${dur(d.stop)} parado · máx ${d.max} km/h</div></div><div class="v">${km(d.dist)} km</div></div>`).join('')
        : '<div class="tg-empty">Ainda sem dias gravados.</div>';
      q('.tg-days').querySelectorAll('[data-d]').forEach(r => r.onclick = () => { sel = r.dataset.d; selTrip = -1; render(); root.scrollIntoView ? window.scrollTo({ top: 0, behavior: 'smooth' }) : 0; });
    }

    function canvas(cv, w, h) {
      const r = window.devicePixelRatio || 1;
      cv.width = Math.round(w * r); cv.height = Math.round(h * r);
      cv.style.width = w + 'px'; cv.style.height = h + 'px';
      const g = cv.getContext('2d'); g.setTransform(r, 0, 0, r, 0, 0); return g;
    }

    // disco de 24 h: meia-noite em cima, sentido horario; faixa de atividade por dentro, velocidade para fora
    function disc(cv, M, S, isToday, big) {
      const W = Math.min(big ? 560 : 340, (root.clientWidth || 360) - 4), g = canvas(cv, W, W), cx = W / 2, cy = W / 2;
      const R = W / 2 - (big ? 34 : 24), r0 = R * 0.42, r1 = R * 0.95, a0 = r0 * 0.78, VMAX = 160;
      const ang = m => (m / 1440) * Math.PI * 2 - Math.PI / 2;
      const cs = getComputedStyle(document.documentElement);
      const muted = cs.getPropertyValue('--muted').trim() || '#8a96a6', line = cs.getPropertyValue('--line').trim() || '#1f2935';
      g.fillStyle = cs.getPropertyValue('--card').trim() || '#141b24';
      g.beginPath(); g.arc(cx, cy, R + (big ? 30 : 21), 0, Math.PI * 2); g.fill();
      // aneis de velocidade
      g.strokeStyle = line; g.lineWidth = 1; g.font = `${big ? 13 : 10}px Roboto,system-ui,sans-serif`; g.fillStyle = muted; g.textAlign = 'center'; g.textBaseline = 'middle';
      for (const v of [40, 80, 120, 160]) { const rr = r0 + (r1 - r0) * v / VMAX; g.beginPath(); g.arc(cx, cy, rr, 0, Math.PI * 2); g.stroke(); }
      // horas
      for (let h = 0; h < 24; h++) {
        const t = ang(h * 60), c = Math.cos(t), s = Math.sin(t);
        g.strokeStyle = h % 6 === 0 ? muted : line; g.lineWidth = h % 6 === 0 ? 1.5 : 1;
        g.beginPath(); g.moveTo(cx + c * a0, cy + s * a0); g.lineTo(cx + c * R, cy + s * R); g.stroke();
        if (h % (big ? 1 : 2) === 0) { g.fillStyle = h % 6 === 0 ? '#f2f5f8' : muted; g.fillText(String(h), cx + c * (R + (big ? 17 : 12)), cy + s * (R + (big ? 17 : 12))); }
      }
      // atividade (anel interno)
      const aw = (r0 - a0) * 0.8, ar = a0 + (r0 - a0) / 2;
      g.lineWidth = aw;
      g.strokeStyle = C.off; g.beginPath(); g.arc(cx, cy, ar, 0, Math.PI * 2); g.stroke();
      for (let m = 0; m < 1440; m++) {
        const v = M[m]; if (isNaN(v)) continue;
        g.strokeStyle = v >= 3 ? C.drive : C.stop;
        g.beginPath(); g.arc(cx, cy, ar, ang(m), ang(m + 1) + 0.002); g.stroke();
      }
      // velocidade (area preenchida, desenhada por trechos ligados)
      const pt = (m, v) => { const t = ang(m), rr = r0 + (r1 - r0) * Math.min(v, VMAX) / VMAX; return [cx + Math.cos(t) * rr, cy + Math.sin(t) * rr]; };
      g.lineWidth = 1.4; g.strokeStyle = C.speed; g.fillStyle = C.speed + '55';
      let m = 0;
      while (m < 1440) {
        if (isNaN(M[m])) { m++; continue; }
        const st = m; g.beginPath(); g.moveTo(...pt(st, 0));
        while (m < 1440 && !isNaN(M[m])) { g.lineTo(...pt(m, M[m])); g.lineTo(...pt(m + 1, M[m])); m++; }
        g.lineTo(...pt(m, 0)); g.closePath(); g.fill(); g.stroke();
      }
      // acima de 110
      g.strokeStyle = C.over; g.setLineDash([4, 4]); g.lineWidth = 1;
      g.beginPath(); g.arc(cx, cy, r0 + (r1 - r0) * 110 / VMAX, 0, Math.PI * 2); g.stroke(); g.setLineDash([]);
      // agora
      if (isToday) {
        const n = new Date(), t = ang(n.getHours() * 60 + n.getMinutes());
        g.strokeStyle = '#f2f5f8'; g.lineWidth = 2;
        g.beginPath(); g.moveTo(cx + Math.cos(t) * a0 * 0.9, cy + Math.sin(t) * a0 * 0.9); g.lineTo(cx + Math.cos(t) * (R + 4), cy + Math.sin(t) * (R + 4)); g.stroke();
      }
      // centro
      g.fillStyle = cs.getPropertyValue('--bg').trim() || '#0a0e13';
      g.beginPath(); g.arc(cx, cy, a0 - aw / 2 - 3, 0, Math.PI * 2); g.fill();
      g.fillStyle = '#f2f5f8'; g.font = `700 ${big ? 40 : 26}px Roboto,system-ui,sans-serif`;
      g.fillText(km(S.dist), cx, cy - (big ? 14 : 9));
      g.fillStyle = muted; g.font = `${big ? 16 : 12}px Roboto,system-ui,sans-serif`;
      g.fillText('km · ' + dur(S.drive), cx, cy + (big ? 20 : 13));
      g.font = `${big ? 12 : 9}px Roboto,system-ui,sans-serif`;
      for (const v of [40, 80, 120]) g.fillText(String(v), cx + 9, cy - (r0 + (r1 - r0) * v / VMAX) + 0.5);
    }

    // velocidade x tempo (e rotacao, fraca, na escala da direita)
    function line(cv, M, R, a, b, big) {
      const W = cv.parentNode.clientWidth - 24 || 320, H = big ? 230 : 170, g = canvas(cv, W, H);
      const L = 34, T = 8, Bm = 22, w = W - L - (R ? 34 : 8), h = H - T - Bm;
      let vmax = 40; for (let m = a; m < b; m++) if (!isNaN(M[m])) vmax = Math.max(vmax, M[m]);
      vmax = Math.ceil((vmax + 5) / 20) * 20;
      const X = m => L + (m - a) / (b - a) * w, Y = v => T + h - v / vmax * h;
      const cs = getComputedStyle(document.documentElement), muted = cs.getPropertyValue('--muted').trim() || '#8a96a6', ln = cs.getPropertyValue('--line').trim() || '#1f2935';
      g.font = '11px Roboto,system-ui,sans-serif'; g.fillStyle = muted; g.strokeStyle = ln; g.lineWidth = 1; g.textBaseline = 'middle';
      for (let v = 0; v <= vmax; v += vmax > 100 ? 40 : 20) { g.beginPath(); g.moveTo(L, Y(v)); g.lineTo(L + w, Y(v)); g.stroke(); g.textAlign = 'right'; g.fillText(v, L - 6, Y(v)); }
      const span = b - a, step = span > 600 ? 120 : span > 240 ? 60 : span > 90 ? 30 : 15;
      g.textAlign = 'center'; g.textBaseline = 'top';
      for (let m = Math.ceil(a / step) * step; m <= b; m += step) { g.beginPath(); g.moveTo(X(m), T); g.lineTo(X(m), T + h); g.stroke(); g.fillText(hm(m), X(m), T + h + 5); }
      // desligado = faixa cinza embaixo
      for (let m = a; m < b; m++) { g.fillStyle = isNaN(M[m]) ? C.off : M[m] >= 3 ? C.drive : C.stop; g.fillRect(X(m), T + h - 3, Math.max(1, X(m + 1) - X(m)), 3); }
      if (R) {
        let rmax = 0; for (let m = a; m < b; m++) if (!isNaN(R[m])) rmax = Math.max(rmax, R[m] * 50);
        rmax = Math.max(3000, Math.ceil(rmax / 1000) * 1000);
        g.strokeStyle = C.rpm + 'aa'; g.lineWidth = 1.2; g.beginPath(); let on = false;
        for (let m = a; m < b; m++) { if (isNaN(R[m])) { on = false; continue; } const y = T + h - R[m] * 50 / rmax * h; if (!on) { g.moveTo(X(m), y); on = true; } else g.lineTo(X(m), y); g.lineTo(X(m + 1), y); }
        g.stroke(); g.fillStyle = C.rpm; g.textAlign = 'left'; g.textBaseline = 'middle';
        g.fillText((rmax / 1000) + 'k', L + w + 6, T + 4); g.fillText('rpm', L + w + 4, T + h / 2);
      }
      g.fillStyle = C.speed + '44'; g.strokeStyle = C.speed; g.lineWidth = 1.6;
      let m = a;
      while (m < b) {
        if (isNaN(M[m])) { m++; continue; }
        g.beginPath(); g.moveTo(X(m), Y(0));
        while (m < b && !isNaN(M[m])) { g.lineTo(X(m), Y(M[m])); g.lineTo(X(m + 1), Y(M[m])); m++; }
        g.lineTo(X(m), Y(0)); g.closePath(); g.fill(); g.stroke();
      }
      if (vmax > 110) { g.strokeStyle = C.over; g.setLineDash([4, 4]); g.beginPath(); g.moveTo(L, Y(110)); g.lineTo(L + w, Y(110)); g.stroke(); g.setLineDash([]); }
      g.fillStyle = muted; g.textAlign = 'left'; g.textBaseline = 'top'; g.fillText('km/h', L + 4, T + 2);
    }

    // km por dia (com horas dirigindo)
    function bars(cv, days, sel, today, big) {
      const W = cv.parentNode.clientWidth - 24 || 320, H = big ? 170 : 130, g = canvas(cv, W, H);
      const cs = getComputedStyle(document.documentElement), muted = cs.getPropertyValue('--muted').trim() || '#8a96a6';
      if (!days.length) return;
      const n = Math.max(7, days.length), bw = W / n, top = 18, bot = 20, h = H - top - bot;
      const mx = Math.max(10, ...days.map(d => d.dist));
      g.font = '11px Roboto,system-ui,sans-serif'; g.textAlign = 'center';
      days.forEach((d, i) => {
        const x = i * bw + bw * 0.18, ww = bw * 0.64, hh = Math.max(2, d.dist / mx * h);
        g.fillStyle = d.d === sel ? C.speed : C.speed + '66';
        g.beginPath(); (g.roundRect ? g.roundRect(x, top + h - hh, ww, hh, 4) : g.rect(x, top + h - hh, ww, hh)); g.fill();
        g.fillStyle = d.d === sel ? '#f2f5f8' : muted; g.textBaseline = 'bottom';
        if (d.dist >= 1) g.fillText(Math.round(d.dist), x + ww / 2, top + h - hh - 3);
        g.textBaseline = 'top'; const x0 = dt(d.d);
        g.fillText(d.d === today ? 'hoje' : WD[x0.getDay()], x + ww / 2, top + h + 5);
      });
      g.fillStyle = muted; g.textAlign = 'left'; g.textBaseline = 'top'; g.fillText('km por dia', 2, 0);
      cv.onclick = e => { const r = cv.getBoundingClientRect(), i = Math.floor((e.clientX - r.left) / bw); if (days[i]) { selDay(days[i].d); } };
    }
    function selDay(d) { sel = d; selTrip = -1; render(); }

    render();
    // largura mudou (girou a tela, aba escondida que apareceu): redesenha
    let rw = root.clientWidth;
    const onSize = () => { if (root.clientWidth && root.clientWidth !== rw) { rw = root.clientWidth; render(); } };
    if (window.ResizeObserver) new ResizeObserver(onSize).observe(root); else window.addEventListener('resize', onSize);
    return { refresh: render, day: () => sel };
  }

  /** Dados de exemplo (previas e demo): hoje com 3 viagens e os ultimos 9 dias. */
  function demo(seed) {
    let s = seed || 7; const rnd = () => (s = (s * 9301 + 49297) % 233280) / 233280;
    const n = new Date(), pd = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
    const today = pd(n), nowM = n.getHours() * 60 + n.getMinutes();
    const dayData = {};
    function build(d, isToday, k) {
      const sp = new Float32Array(1440).fill(NaN), rp = new Float32Array(1440).fill(NaN);
      const plan = isToday ? [[Math.max(0, nowM - 560), 46, 'city'], [Math.max(60, nowM - 330), 28, 'city'], [Math.max(120, nowM - 125), 126, 'road']]
        : [[7 * 60 + 20 + Math.round(rnd() * 40), 30 + Math.round(rnd() * 30), 'city'], [17 * 60 + Math.round(rnd() * 90), 35 + Math.round(rnd() * 40), k % 3 ? 'city' : 'road']];
      if (!isToday && k === 2) plan.push([9 * 60, 160, 'road']);
      for (const [st, len, kind] of plan) {
        let v = 0;
        for (let m = st; m < st + len && m < 1440; m++) {
          if (isToday && m > nowM) break;
          const lightStop = kind === 'city' && rnd() < 0.12;
          const target = lightStop ? 0 : kind === 'road' ? 85 + rnd() * 40 : 25 + rnd() * 35;
          v = Math.max(0, v + (target - v) * 0.5 + (rnd() - 0.5) * 8);
          if (m < st + 2) v = rnd() * 4;
          sp[m] = Math.round(v); rp[m] = Math.round((v < 3 ? 800 : 1400 + v * 14 + rnd() * 400) / 50);
        }
      }
      const tr = arr => { const out = []; let cur = null, st = 0; for (let m = 0; m < 1440; m++) { if (isNaN(arr[m])) { if (cur) { out.push([st, cur]); cur = null; } continue; } if (!cur) { cur = ''; st = m; } cur += pad(Math.min(254, arr[m]).toString(16)); } if (cur) out.push([st, cur]); return out; };
      // resumo igual ao Tacho.java (minuto a minuto)
      let drive = 0, stop = 0, dist = 0, max = 0, over = 0, first = -1, last = -1; const trips = []; let ta = -1, tb = -1, td = 0, tk = 0, tm = 0, gap = 0, cont = 0;
      for (let m = 0; m < 1440; m++) {
        const v = sp[m], h = !isNaN(v), mv = h && v >= 3;
        if (h) { if (first < 0) first = m; last = m + 1; dist += v * 0.85 / 60; max = Math.max(max, v); if (v > 110) over += 60; if (mv) drive += 60; else stop += 60; }
        if (mv) { if (ta < 0) { ta = m; td = tk = tm = 0; } tb = m + 1; gap = 0; td += 60; tk += v * 0.85 / 60; tm = Math.max(tm, v); }
        else if (ta >= 0) { gap += 60; if (gap >= 900) { trips.push({ a: ta, b: tb, drive: td, dist: Math.round(tk * 10) / 10, max: tm }); cont = Math.max(cont, td); ta = -1; } }
      }
      if (ta >= 0) { trips.push({ a: ta, b: tb, drive: td, dist: Math.round(tk * 10) / 10, max: tm }); cont = Math.max(cont, td); }
      let rest = 0; for (let i = 1; i < trips.length; i++) rest += (trips[i].a - trips[i - 1].b) * 60;
      const sum = { d, drive, stop, dist: Math.round(dist * 10) / 10, max, over, avg: drive ? Math.round(dist / (drive / 3600)) : 0, first, last, cont, rest, trips };
      dayData[d] = { sum, trace: tr(sp), rpm: tr(rp) };
      return sum;
    }
    const days = [];
    for (let k = 0; k < 10; k++) { const d = new Date(n); d.setDate(d.getDate() - k); if (k === 4) continue; days.push(build(pd(d), k === 0, k)); }
    return { today, days: () => days, day: d => dayData[d], live: () => ({ on: true, v: 92, rpm: 2650, state: 'drive' }) };
  }

  window.TachoView = { mount, demo, minutes, dur };
})();
