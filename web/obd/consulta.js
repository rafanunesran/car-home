// Tela de consulta de codigos de erro (usa window.DTC de codigos.js). Mesma tela na central e no celular.
// DTCConsulta.mount(elemento, { car: 'Nissan Tiida 2012', mine: [{code, desc, open}], big: true })
// DTCConsulta.open(codigo, opts) mostra a ficha em uma janela por cima (celular: toque no codigo do erro).
(function () {
  const css = `
.dq-search{display:flex;gap:8px}
.dq-search input{flex:1;font-size:20px;letter-spacing:.04em;background:var(--bg);color:var(--text);border:1px solid var(--line);border-radius:14px;padding:14px 16px;outline:none;min-width:0;text-overflow:ellipsis}
.dq-search input::placeholder{font-size:.8em;letter-spacing:0}
.dq-search input:focus{border-color:var(--accent)}
.dq-hint{color:var(--muted);font-size:14px;margin:8px 2px 0}
.dq-chips{display:flex;flex-wrap:wrap;gap:8px;margin-top:12px}
.dq-chip{background:var(--card2);color:var(--text);border:0;border-radius:999px;padding:9px 14px;font-size:15px}
.dq-chip.warn{background:#2e2310;color:var(--warn);border:1px solid var(--warn)}
.dq-list{margin-top:12px;background:var(--card);border-radius:16px;overflow:hidden}
.dq-it{display:flex;gap:12px;align-items:center;padding:13px 14px;border-top:1px solid var(--line);cursor:pointer}
.dq-it:first-child{border-top:0}
.dq-it b{min-width:64px;font-variant-numeric:tabular-nums;font-size:17px}
.dq-it .t{flex:1;font-size:15px}
.dq-dot{width:10px;height:10px;border-radius:50%;flex:0 0 auto}
.dq-s1{background:var(--ok)}.dq-s2{background:var(--warn)}.dq-s3{background:var(--bad)}.dq-s0{background:var(--muted)}
.dq-card{background:var(--card);border-radius:18px;padding:16px;margin-top:12px}
.dq-code{font-size:38px;font-weight:800;letter-spacing:.06em;font-variant-numeric:tabular-nums}
.dq-title{font-size:19px;font-weight:600;margin-top:4px;line-height:1.3}
.dq-area{color:var(--muted);font-size:14px;margin-top:6px}
.dq-sev{display:flex;gap:10px;align-items:center;border-radius:12px;padding:10px 12px;margin-top:12px;font-size:15px}
.dq-sev.s1{background:#12261b;color:#8ee6b2}.dq-sev.s2{background:#2e2310;color:#ffd27a}.dq-sev.s3{background:#33151a;color:#ff9a9a}.dq-sev.s0{background:var(--card2);color:var(--muted)}
.dq-h{font-size:13px;letter-spacing:.08em;text-transform:uppercase;color:var(--accent);margin:16px 0 6px}
.dq-card ol{margin:0;padding-left:22px}.dq-card li{margin:4px 0;font-size:16px}
.dq-card p{margin:0;font-size:16px;line-height:1.45}
.dq-on{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:14px}
.dq-on a{display:flex;flex-direction:column;align-items:center;gap:2px;text-decoration:none;border-radius:14px;padding:12px 8px;font-size:15px;font-weight:600;text-align:center}
.dq-on a small{font-weight:400;font-size:12px;opacity:.8}
.dq-ia{background:linear-gradient(135deg,#5b6cff,#a35bff);color:#fff}
.dq-gg{background:var(--card2);color:var(--text)}
.dq-car{display:flex;gap:8px;align-items:center;margin-top:10px;color:var(--muted);font-size:14px}
.dq-car input{flex:1;background:transparent;border:0;border-bottom:1px dashed var(--line);color:var(--text);font-size:14px;padding:4px 2px;outline:none;min-width:0}
.dq-empty{color:var(--muted);text-align:center;padding:18px 8px;font-size:15px}
.dq-back{background:transparent;border:0;color:var(--accent);font-size:16px;padding:4px 0;margin-top:10px}
.dq-ov{position:fixed;inset:0;background:#000a;z-index:20;display:flex;align-items:flex-end;justify-content:center}
.dq-ov .dq-sheet{background:var(--bg);width:100%;max-width:560px;max-height:88vh;overflow:auto;border-radius:20px 20px 0 0;padding:6px 14px calc(18px + env(safe-area-inset-bottom))}
.dq-ov .dq-x{display:flex;justify-content:space-between;align-items:center;padding:8px 2px 0;color:var(--muted)}
.dq-ov .dq-x button{background:var(--card2);border:0;color:var(--text);border-radius:12px;padding:8px 14px;font-size:15px}
.dq-big .dq-search input{font-size:26px;padding:18px}
.dq-big .dq-it b{font-size:21px;min-width:80px}.dq-big .dq-it .t{font-size:18px}.dq-big .dq-it{padding:16px 18px}
.dq-big .dq-chip{font-size:18px;padding:12px 18px}
.dq-big .dq-code{font-size:48px}.dq-big .dq-title{font-size:23px}
.dq-big .dq-card li,.dq-big .dq-card p,.dq-big .dq-sev{font-size:19px}
.dq-big .dq-on a{font-size:18px;padding:16px 8px}
`;
  const SEV = { 0: ['ℹ', 'Código fora da base: use a IA ou a pesquisa para saber o defeito exato.'], 1: ['✅', 'Pode continuar rodando. Resolva quando der.'],
    2: ['⚠', 'Verifique logo: pode piorar, aumentar o consumo ou estragar outras peças.'], 3: ['⛔', 'Grave: evite rodar e leve para a oficina.'] };
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  let styled = false;
  const style = () => { if (styled) return; styled = true; const s = document.createElement('style'); s.textContent = css; document.head.appendChild(s); };
  const carName = o => (localStorage.dtcCar || o.car || '').trim();
  const target = () => /CarHomeCentral/.test(navigator.userAgent) ? '_self' : '_blank';

  function ficha(code, o, desc) {
    const e = DTC.get(code);
    if (!e) return '';
    const sev = SEV[e.sev] || SEV[0], car = carName(o), title = e.generic ? (desc || 'Código não está na base') : e.t;
    return `<div class="dq-card">
      <div class="dq-code">${esc(e.code)}</div>
      <div class="dq-title">${esc(title)}</div>
      <div class="dq-area">${esc(e.area)}${e.maker && !e.generic ? '' : e.maker ? ' · varia de montadora para montadora' : ' · código padrão (igual em todo carro)'}</div>
      <div class="dq-sev s${e.sev}"><span style="font-size:22px">${sev[0]}</span><span>${sev[1]}</span></div>
      ${e.causas.length ? `<div class="dq-h">Causas mais comuns</div><ol>${e.causas.map(c => `<li>${esc(c)}</li>`).join('')}</ol>` : ''}
      ${e.fazer ? `<div class="dq-h">O que fazer</div><p>${esc(e.fazer)}</p>` : ''}
      <div class="dq-h">Saber mais</div>
      <div class="dq-on">
        <a class="dq-ia" href="${esc(DTC.ia(e.code, car, e.generic ? desc : e.t))}" target="${target()}" rel="noopener">🤖 Perguntar à IA<small>resposta para o seu carro</small></a>
        <a class="dq-gg" href="${esc(DTC.google(e.code, car))}" target="${target()}" rel="noopener">🔎 Pesquisar<small>no Google</small></a>
      </div>
      <div class="dq-car">🚗 Carro:<input class="dq-carin" value="${esc(car)}" placeholder="ex.: Nissan Tiida 2012 1.8"></div>
    </div>`;
  }
  function bindCar(root, o, rerender) {
    root.querySelectorAll('.dq-carin').forEach(i => i.onchange = () => { localStorage.dtcCar = i.value.trim(); o.car = i.value.trim(); rerender(); });
  }

  function mount(el, o = {}) {
    style();
    el.classList.toggle('dq-big', !!o.big);
    let q = '', sel = null, selDesc = '';
    el.innerHTML = `<div class="dq-search"><input class="dq-q" placeholder="Código (P0171) ou palavra (lambda, catalisador…)" autocapitalize="characters" autocomplete="off" spellcheck="false" enterkeyhint="search"></div>
      <div class="dq-hint">${DTC.count()} códigos com causas e solução, funciona sem internet. Para os outros, use a IA ou a pesquisa.</div><div class="dq-out"></div>`;
    const inp = el.querySelector('.dq-q'), out = el.querySelector('.dq-out');
    function draw() {
      if (sel) { out.innerHTML = ficha(sel, o, selDesc) + '<button class="dq-back">‹ Voltar à lista</button>'; out.querySelector('.dq-back').onclick = clear; bindCar(out, o, draw); return; }
      const up = q.toUpperCase().replace(/\s+/g, '');
      if (!q.trim()) {
        const mine = (o.mine || []).filter((m, i, a) => a.findIndex(x => x.code === m.code) === i);
        const pop = ['P0171', 'P0300', 'P0420', 'P0011', 'P0101', 'P0128', 'P0442', 'P0500'];
        out.innerHTML = (mine.length ? `<div class="dq-hint" style="margin-top:14px">Erros do seu carro</div><div class="dq-chips">${mine.map(m => `<button class="dq-chip ${m.open ? 'warn' : ''}" data-c="${esc(m.code)}" data-d="${esc(m.desc || '')}">${m.open ? '● ' : ''}${esc(m.code)}</button>`).join('')}</div>` : '')
          + `<div class="dq-hint" style="margin-top:14px">Mais comuns</div><div class="dq-chips">${pop.map(c => `<button class="dq-chip" data-c="${c}">${c}</button>`).join('')}</div>`;
      } else {
        const res = DTC.search(q);
        let html = '';
        if (DTC.isCode(up) && !DTC.db[up]) { sel = up; selDesc = ''; return draw(); }
        if (DTC.isCode(up) && res.length === 1) { sel = up; return draw(); }
        html = res.length ? `<div class="dq-list">${res.map(e => `<div class="dq-it" data-c="${e.code}"><span class="dq-dot dq-s${e.sev}"></span><b>${e.code}</b><span class="t">${esc(e.t)}</span></div>`).join('')}</div>`
          : `<div class="dq-empty">Nada encontrado na base para “${esc(q)}”.<br>Digite o código completo (ex.: P1234) para ver o que ele indica e perguntar à IA.</div>`;
        out.innerHTML = html;
      }
      out.querySelectorAll('[data-c]').forEach(b => b.onclick = () => { sel = b.dataset.c; selDesc = b.dataset.d || ''; draw(); });
    }
    function clear() { sel = null; if (DTC.isCode(q.toUpperCase().replace(/\s+/g, ''))) { q = ''; inp.value = ''; } draw(); }
    inp.oninput = () => { q = inp.value; sel = null; draw(); };
    draw();
    return { show(code, desc) { sel = String(code).toUpperCase(); selDesc = desc || ''; draw(); }, back() { if (!sel && !q) return false; if (!sel) { q = ''; inp.value = ''; draw(); return true; } clear(); return true; } };
  }

  function open(code, o = {}, desc = '') {
    style();
    const ov = document.createElement('div');
    ov.className = 'dq-ov' + (o.big ? ' dq-big' : '');
    const draw = () => {
      ov.innerHTML = `<div class="dq-sheet"><div class="dq-x"><span>Consulta de código de erro</span><button>Fechar</button></div>${ficha(code, o, desc)}</div>`;
      ov.querySelector('.dq-x button').onclick = () => ov.remove();
      bindCar(ov, o, draw);
    };
    ov.onclick = e => { if (e.target === ov) ov.remove(); };
    draw();
    document.body.appendChild(ov);
  }

  window.DTCConsulta = { mount, open };
})();
