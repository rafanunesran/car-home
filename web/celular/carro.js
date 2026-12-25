// Aba "Carro" do Car Home no celular: plano de manutencao, lembretes, gastos/abastecimentos,
// documentos e vencimentos. Funciona so com o login (dados em users/{uid}/garage), com ou sem
// central pareada. Com central: km vem dela (info.odo) e os avisos vao para a tela do carro.

const PLANO_TIIDA = [
  // [id, nome, km, meses, nota]
  ['oleo', 'Óleo do motor e filtro de óleo', 10000, 12, 'Uso severo (trânsito pesado, estrada de terra, viagens curtas): metade do intervalo.'],
  ['ar_motor', 'Filtro de ar do motor', 20000, 24, ''],
  ['ar_cabine', 'Filtro do ar-condicionado', 10000, 12, ''],
  ['velas', 'Velas de ignição', 40000, 48, ''],
  ['freio_fluido', 'Fluido de freio', 40000, 24, ''],
  ['freio_pastilha', 'Revisar pastilhas e discos de freio', 10000, 12, ''],
  ['arrefecimento', 'Líquido de arrefecimento', 40000, 24, ''],
  ['correia', 'Correia de acessórios (alternador/ar)', 40000, 48, ''],
  ['rodizio', 'Rodízio dos pneus', 10000, 0, ''],
  ['alinhamento', 'Alinhamento e balanceamento', 10000, 12, ''],
  ['bateria', 'Bateria', 0, 36, 'Teste a bateria a cada revisão.'],
  ['palhetas', 'Palhetas do limpador', 0, 12, ''],
  ['pneus', 'Pneus', 50000, 60, 'Troque antes se o desgaste chegar ao TWI.'],
];
const CATS = {
  comb: ['⛽', 'Combustível', '#4fc3f7'], manut: ['🔧', 'Manutenção', '#ffb300'], lav: ['🧽', 'Lavagem', '#ab7df8'],
  estac: ['🅿', 'Estacionamento e pedágio', '#26c6da'], seguro: ['🛡', 'Seguro', '#66bb6a'], taxas: ['🏛', 'IPVA e taxas', '#ef5350'],
  multa: ['🚨', 'Multas', '#ff7043'], financ: ['🏦', 'Financiamento', '#8d6e63'], acess: ['🧰', 'Peças e acessórios', '#ffd54f'], outro: ['•', 'Outros', '#90a4ae'],
};
const DOCS = {
  ipva: ['IPVA', 'taxas', 'anual'], lic: ['Licenciamento', 'taxas', 'anual'], seguro: ['Seguro do carro', 'seguro', 'anual'],
  financ: ['Parcela do financiamento', 'financ', 'mensal'], cnh: ['CNH', 'outro', ''], outro: ['Outro', 'outro', ''],
};
// Licenciamento em SP: mes de vencimento pelo final da placa (Detran-SP).
const LIC_SP = { 1: 7, 2: 7, 3: 8, 4: 8, 5: 9, 6: 9, 7: 10, 8: 10, 9: 11, 0: 12 };

let C; // contexto vindo do index.html
let S; // armazenamento (Firebase ou demonstracao)
let uid, garage = {}, vid = null, sub = 'manut', off = [], syncT = null, lastSync = '';
const $ = s => document.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const brl = v => 'R$ ' + (+v || 0).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const brl0 = v => 'R$ ' + Math.round(+v || 0).toLocaleString('pt-BR');
const kmf = v => Math.round(+v || 0).toLocaleString('pt-BR');
const today = () => new Date().toISOString().slice(0, 10);
const parseD = s => s ? new Date(s + 'T12:00:00') : null;
const fmtD = s => s ? parseD(s).toLocaleDateString('pt-BR') : '';
const addMonths = (s, m) => { const d = parseD(s); d.setMonth(d.getMonth() + m); return d.toISOString().slice(0, 10); };
const daysTo = s => Math.round((parseD(s) - parseD(today())) / 86400000);
const num = v => { const n = parseFloat(String(v ?? '').replace(/\./g, '').replace(',', '.')); return isNaN(n) ? 0 : n; };
const numDec = v => { const n = parseFloat(String(v ?? '').replace(',', '.')); return isNaN(n) ? 0 : n; };
const list = o => Object.entries(o || {}).map(([id, v]) => ({ id, ...v }));
function quando(d) {
  if (d === 0) return 'hoje'; if (d === 1) return 'amanhã'; if (d === -1) return 'ontem';
  const a = Math.abs(d), t = a < 45 ? `${a} dias` : a < 540 ? `${Math.round(a / 30.4)} ${Math.round(a / 30.4) === 1 ? 'mês' : 'meses'}` : `${(a / 365).toFixed(1).replace('.', ',')} anos`;
  return d > 0 ? 'em ' + t : 'há ' + t;
}

// ------------------------------------------------------------ armazenamento
function firebaseStore(B) {
  return { watch: (p, cb) => B.watch(p, cb), set: (p, v) => B.set(p, v), remove: p => B.remove(p), get: p => B.get(p),
    push: async (p, v) => B.push(p, v) };
}
function demoStore() {
  const root = { users: { demo: demoData() } };
  const subs = [];
  const at = p => p.split('/').reduce((o, k) => o == null ? undefined : o[k], root);
  const put = (p, v) => { const ks = p.split('/'); let o = root; ks.slice(0, -1).forEach(k => o = o[k] = o[k] || {}); if (v === null || v === undefined) delete o[ks.at(-1)]; else o[ks.at(-1)] = v; };
  const fire = () => subs.forEach(([p, cb]) => cb(structuredClone(at(p) ?? null)));
  return {
    watch: (p, cb) => { const s = [p, cb]; subs.push(s); setTimeout(() => cb(structuredClone(at(p) ?? null)), 0); return () => subs.splice(subs.indexOf(s), 1); },
    set: async (p, v) => { put(p, structuredClone(v)); fire(); }, remove: async p => { put(p, null); fire(); },
    get: async p => structuredClone(at(p) ?? null),
    push: async (p, v) => { const k = 'k' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6); put(p + '/' + k, { ...v, at: Date.now() }); fire(); return k; },
  };
}
function demoData() {
  const d = n => { const x = new Date(); x.setDate(x.getDate() - n); return x.toISOString().slice(0, 10); };
  const km = 148620;
  const plano = {};
  PLANO_TIIDA.forEach(([id, nome, k, m]) => plano[id] = { nome, km: k, meses: m, on: true });
  const last = { oleo: [km - 9520, 340], ar_motor: [km - 14620, 400], ar_cabine: [km - 4000, 240], velas: [km - 20000, 700],
    freio_fluido: [km - 30000, 790], freio_pastilha: [km - 1200, 18], arrefecimento: [km - 9000, 400], correia: [km - 20000, 700],
    rodizio: [km - 2900, 100], alinhamento: [km - 2900, 100], bateria: [km - 15000, 600], palhetas: [km - 8000, 300], pneus: [km - 20000, 760] };
  for (const k in last) { plano[k].lastKm = last[k][0]; plano[k].lastDate = d(last[k][1]); }
  const gastos = {}; let i = 0;
  const g = (dd, cat, valor, extra = {}) => gastos['g' + (i++)] = { data: d(dd), cat, valor, ...extra };
  [[4, 38.2, 6.0], [12, 35.0, 6.0], [21, 37.4, 5.95], [33, 36.1, 5.89], [44, 39.0, 5.89], [57, 34.2, 5.79], [70, 38.8, 5.79], [84, 36.5, 5.69], [99, 37.0, 5.69], [113, 35.5, 5.75], [128, 38.1, 5.75], [142, 36.9, 5.75], [157, 37.7, 5.69], [171, 36.0, 5.69]]
    .reduce((kk, [dd, l, p], n) => { g(dd, 'comb', +(l * p).toFixed(2), { litros: l, preco: p, comb: 'Gasolina', cheio: true, km: kk }); return kk - Math.round(l * (10.6 + (n % 4) * 0.5)); }, km - 140);
  g(18, 'manut', 260, { desc: 'Pastilhas dianteiras', km: km - 1200, foto: '' });
  g(25, 'lav', 60, { desc: 'Lavagem completa' }); g(55, 'lav', 60, { desc: 'Lavagem completa' }); g(86, 'lav', 45, { desc: 'Lavagem simples' });
  g(100, 'manut', 680, { desc: 'Revisão 140 mil km (óleo, filtros)', km: km - 3900 });
  g(130, 'estac', 38, { desc: 'Estacionamento shopping' }); g(62, 'acess', 89.9, { desc: 'Palhetas novas' });
  g(300, 'taxas', 1180, { desc: 'IPVA 2026' }); g(70, 'taxas', 174.08, { desc: 'Licenciamento 2026' }); g(265, 'seguro', 2350, { desc: 'Seguro anual' });
  const docs = {
    a: { tipo: 'ipva', nome: 'IPVA 2027', venc: d(-41), valor: 1150, rep: 'anual' },
    b: { tipo: 'seguro', nome: 'Seguro do carro', venc: d(-99), valor: 2400, rep: 'anual' },
    c: { tipo: 'lic', nome: 'Licenciamento 2027', venc: '2027-10-30', valor: 180, rep: 'anual' },
    e: { tipo: 'cnh', nome: 'CNH do motorista', venc: '2029-08-20', rep: '' },
  };
  const servicos = {
    s1: { data: d(18), km: km - 1200, itens: ['freio_pastilha'], desc: 'Pastilhas dianteiras', valor: 260, oficina: 'Oficina do Zé' },
    s2: { data: d(100), km: km - 3900, itens: ['rodizio', 'alinhamento'], desc: 'Rodízio, alinhamento e balanceamento', valor: 140, oficina: 'Pneus Center' },
    s3: { data: d(340), km: km - 9520, itens: ['oleo'], desc: 'Troca de óleo 5W30 sintético + filtro', valor: 290, oficina: 'Oficina do Zé' },
  };
  return { vehicle: { placa: 'ABC1D23' }, garage: { v1: { nome: 'Tiida 2012', placa: 'ABC1D23', car: 'demo', km, kmAt: today(), kmlog: { a: { km: km - 6000, t: d(160) }, b: { km, t: today() } }, plano, gastos, docs, servicos } } };
}

// ------------------------------------------------------------ inicio
export function initCarro(ctx) {
  C = ctx;
  const host = $('#t-carro');
  host.innerHTML = `
    <div class="cr-top"><select id="cr-veh"></select><button class="fit" id="cr-veh-edit" title="Editar carro">✎</button></div>
    <div id="cr-alert"></div>
    <div class="seg cr-seg" id="cr-seg">
      <button data-sub="manut" class="on">Manutenção</button><button data-sub="gastos">Gastos</button>
      <button data-sub="docs">Documentos</button><button data-sub="consulta">Consulta</button>
    </div>
    <div id="cr-manut"></div><div id="cr-gastos" class="hide"></div><div id="cr-docs" class="hide"></div><div id="cr-consulta" class="hide"></div>
    <button class="cr-fab" id="cr-fab">+ Registrar serviço</button>
    <div class="cr-sheet hide" id="cr-sheet"><div class="cr-panel" id="cr-panel"></div></div>`;
  // a consulta veicular (outra parte do site) vira uma sub-secao daqui
  const cons = document.getElementById('t-consulta');
  if (cons) { cons.classList.remove('hide', 'page'); $('#cr-consulta').appendChild(cons); }
  host.querySelectorAll('[data-sub]').forEach(b => b.onclick = () => showSub(b.dataset.sub));
  $('#cr-fab').onclick = () => ({ manut: () => formServico(), gastos: () => formGasto(), docs: () => formDoc() })[sub]?.();
  $('#cr-veh').onchange = e => { if (e.target.value === '+') { e.target.value = vid; formVeiculo(null); } else { vid = e.target.value; localStorage.crVid = vid; render(); } };
  $('#cr-veh-edit').onclick = () => formVeiculo(vid);
  $('#cr-sheet').onclick = e => { if (e.target.id === 'cr-sheet') closeSheet(); };
  // a folha fica no body para abrir de qualquer aba (ex.: toque no manometro do tanque no Painel)
  document.querySelectorAll('body > #cr-sheet').forEach(x => x.remove());
  document.body.appendChild($('#cr-sheet'));
}

/** Atalho: toque no manometro do tanque (Painel) abre direto o "Enchi o tanque". */
export function abrirEnchiTanque() {
  if (!S || !vid) { C.toast('Cadastre o carro na aba 🚗 Carro primeiro'); return; }
  formGasto(null, true);
}

/** Painel do celular: km total atual (do carro cadastrado; sem cadastro, direto da central). */
export function kmPainel() {
  if (vid && garage[vid]) {
    const k = kmNow();
    return k.km ? { ...k, sub: kmSub(k) } : null;
  }
  const o = odoCentral();
  return o ? { km: Math.round(o.km), est: false, fonte: 'central', sub: kmSub({ fonte: 'central', ...o }) } : null;
}
function kmSub(k) {
  if (k.fonte !== 'central') return k.est ? 'estimado pela média de km por dia' : 'informado por você';
  return (k.chk && /obd|ecu/.test(k.src) ? '✓ conferido com o carro ' + kmQuando(k.chk) + ' · ' : '') + 'atualizado ' + (kmQuando(k.at) || 'ao ligar o carro');
}

/** Chamado pelo index.html quando o usuario entra (com ou sem carro pareado). */
export function startCarro(B, demo) {
  off.forEach(f => { try { f && f(); } catch {} }); off = [];
  S = demo ? demoStore() : firebaseStore(B);
  uid = demo ? 'demo' : B.uid();
  // sem internet: mostra a ultima copia guardada no aparelho
  const ck = 'crGarage:' + uid;
  if (!demo) { try { const c = JSON.parse(localStorage[ck] || 'null'); if (c && !Object.keys(garage).length) { garage = c; vid = garage[localStorage.crVid] ? localStorage.crVid : Object.keys(garage)[0] || null; render(); } } catch {} }
  off.push(S.watch(`users/${uid}/garage`, v => {
    garage = v || {};
    if (!demo) try { localStorage[ck] = JSON.stringify(garage); } catch {}
    const ids = Object.keys(garage);
    if (!ids.length) { vid = null; render(); return; }
    if (!garage[vid]) vid = garage[localStorage.crVid] ? localStorage.crVid : ids[0];
    autoLink();
    render();
  }));
}

/** O index.html avisa quando a aba Carro abre. */
export function showCarro() { render(); }

/** O index.html avisa quando chegam dados novos da central (para km e avisos). */
export function centralChanged() { if (!vid) return; autoLink(); importEvents(); render(); }

// Com um carro so na conta e a central pareada, esse carro E o da central: liga sozinho.
// Antes era preciso marcar em ✎, e sem isso o "Enchi o tanque" do celular nao chegava na central
// (e o que a central marcava nao vinha). Tambem religa se a central foi reinstalada (id novo).
let linking = false;
function autoLink() {
  const car = C.car(), ids = Object.keys(garage);
  if (!car || ids.length !== 1 || linking || !S || uid === 'demo') return;
  const id = ids[0];
  if (garage[id].car === car) return;
  linking = true;
  garage[id].car = car;
  S.set(`users/${uid}/garage/${id}/car`, car).catch(() => {}).finally(() => { linking = false; });
}

// Eventos feitos na central (servico "Ja fiz", abastecimento) entram no historico e nos gastos.
let importing = false;
async function importEvents() {
  const v = V(), info = C.info();
  if (importing || !v.car || v.car !== C.car() || !info?.events) return;
  const evs = (Array.isArray(info.events) ? info.events : Object.values(info.events)).filter(e => e && e.id && !v.imported?.[e.id]);
  if (!evs.length) return;
  importing = true;
  try {
    for (const e of evs) {
      await S.set(P('imported', e.id), true);
      if (e.t === 'fuel') {
        const valor = e.valor || (e.litros && e.preco ? +(e.litros * e.preco).toFixed(2) : 0);
        await S.push(P('gastos'), { data: e.data || today(), cat: 'comb', valor, litros: e.litros || null, preco: e.preco || null, comb: e.comb || 'Gasolina', cheio: true, km: e.km || null, desc: 'Marcado na central' });
      } else if (e.t === 'done' && V().plano?.[e.item]) {
        await S.push(P('servicos'), { data: e.data || today(), km: e.km || null, itens: [e.item], desc: V().plano[e.item].nome + ' (marcado na central)', valor: 0 });
        await S.set(P('plano', e.item, 'lastDate'), e.data || today());
        if (e.km) await S.set(P('plano', e.item, 'lastKm'), e.km);
      }
    }
    C.toast('Novidades da central registradas ✓');
  } finally { importing = false; }
}

// Para a Consulta (e outras partes do site): carro selecionado e aviso quando muda.
window.carroAtual = () => vid ? { id: vid, ...garage[vid], plano: undefined, gastos: undefined, servicos: undefined, docs: undefined, kmlog: undefined, imported: undefined } : null;
window.carroSalvar = async campos => { if (!vid) return; for (const [k, v] of Object.entries(campos || {})) if (/^[a-zA-Z]\w{0,30}$/.test(k) && !['plano', 'gastos', 'servicos', 'docs', 'kmlog', 'imported'].includes(k)) await S.set(P(k), v ?? null); };
let lastVidSent = null;
function announce() { const key = vid + '|' + (garage[vid]?.placa || ''); if (key === lastVidSent) return; lastVidSent = key; window.dispatchEvent(new CustomEvent('carro-change', { detail: window.carroAtual() })); }

function showSub(s) {
  sub = s;
  document.querySelectorAll('#cr-seg button').forEach(b => b.classList.toggle('on', b.dataset.sub === s));
  for (const k of ['manut', 'gastos', 'docs', 'consulta']) $('#cr-' + k).classList.toggle('hide', k !== s);
  const fab = $('#cr-fab');
  fab.classList.toggle('hide', s === 'consulta' || !vid);
  fab.textContent = { manut: '+ Registrar serviço', gastos: '+ Gasto', docs: '+ Vencimento' }[s] || '';
  if (s === 'consulta' && typeof window.openConsulta === 'function') window.openConsulta();
  if (s === 'consulta' && !document.getElementById('t-consulta')) $('#cr-consulta').innerHTML = '<div class="card"><h2>🔎 Consulta</h2><p class="muted">A consulta do veículo (FIPE, recall, débitos) chega em breve aqui.</p></div>';
  scrollTo(0, 0);
}

const V = () => garage[vid] || {};
const P = (...k) => `users/${uid}/garage/${vid}` + (k.length ? '/' + k.join('/') : '');

// ------------------------------------------------------------ quilometragem
// Ordem: odometro da central (se este carro estiver ligado a ela) > ultimo km informado + media diaria.
function kmNow() {
  const v = V();
  const info = C.info(), live = C.live();
  const linked = v.car && v.car === C.car();
  const o = linked ? odoCentral() : null, t = v.kmTyped;
  // digitado depois da ultima leitura da central: vale o digitado ate ela responder
  if (o && t?.ms > o.at) return { km: num(t.km), est: false, fonte: 'manual' };
  if (o) return { km: Math.round(o.km), est: false, fonte: 'central', at: o.at, chk: o.chk, src: o.src };
  const base = num(v.km), per = kmPorDia();
  const dias = v.kmAt ? Math.max(0, daysTo(today()) - daysTo(v.kmAt)) : 0;
  if (!base) return { km: 0, est: true, fonte: 'nenhum' };
  return { km: Math.round(base + (per || 0) * dias), est: dias > 0 && per > 0, fonte: 'manual' };
}
// Km mais novo que a central mandou (live ou info; o mais recente ganha). 9.0: vem com hora e origem.
function odoCentral() {
  const a = [C.live(), C.info()].filter(x => x?.odo).sort((x, y) => (y.odoAt || 0) - (x.odoAt || 0))[0];
  return a ? { km: a.odo, at: a.odoAt || 0, chk: a.odoChk || 0, src: a.odoSrc || '' } : null;
}
function kmQuando(ms) {
  if (!ms) return '';
  const d = new Date(ms), h = d.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
  const ont = new Date(); ont.setDate(ont.getDate() - 1);
  if (d.toDateString() === new Date().toDateString()) return 'hoje ' + h;
  if (d.toDateString() === ont.toDateString()) return 'ontem ' + h;
  return d.toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' }) + ' ' + h;
}
function kmPorDia() {
  const v = V();
  const pts = [...list(v.kmlog).map(x => [x.t, num(x.km)]), ...list(v.gastos).filter(g => g.km).map(g => [g.data, num(g.km)]), ...list(v.servicos).filter(s => s.km).map(s => [s.data, num(s.km)])]
    .filter(p => p[0] && p[1]).sort((a, b) => a[0] < b[0] ? -1 : 1);
  if (pts.length < 2) return 0;
  const a = pts[0], b = pts[pts.length - 1];
  const dias = (parseD(b[0]) - parseD(a[0])) / 86400000;
  return dias >= 7 && b[1] > a[1] ? (b[1] - a[1]) / dias : 0;
}

// ------------------------------------------------------------ status do plano
function itens() {
  const now = kmNow().km;
  return list(V().plano).filter(p => p.on !== false).map(p => {
    const r = { ...p };
    if (!p.lastKm && !p.lastDate) { r.st = 'sem'; r.ord = 1e9; r.txt = 'Toque para dizer quando foi feito'; return r; }
    const modo = p.modo || 'ambos', antKm = p.antKm ?? 1000, antDias = p.antDias ?? 30;
    let ratio = 0, parts = [];
    if (modo !== 'tempo' && p.km && p.lastKm) { r.faltaKm = num(p.lastKm) + num(p.km) - now; ratio = Math.max(ratio, (now - num(p.lastKm)) / num(p.km)); }
    if (modo !== 'km' && p.meses && p.lastDate) { r.faltaDias = daysTo(addMonths(p.lastDate, num(p.meses))); ratio = Math.max(ratio, 1 - r.faltaDias / (num(p.meses) * 30.4)); }
    const late = (r.faltaKm ?? 1) < 0 || (r.faltaDias ?? 1) < 0;
    if (r.faltaKm === undefined && r.faltaDias === undefined) { r.st = 'sem'; r.ord = 1e9; r.txt = 'Toque para dizer quando foi feito'; return r; }
    const soon = (r.faltaKm ?? 1e9) <= antKm || (r.faltaDias ?? 1e9) <= antDias;
    r.st = late ? 'late' : soon ? 'soon' : 'ok';
    r.ratio = Math.min(1, Math.max(0, ratio));
    if (late) {
      if ((r.faltaKm ?? 1) < 0) parts.push(`passou ${kmf(-r.faltaKm)} km`);
      if ((r.faltaDias ?? 1) < 0) parts.push(`venceu ${quando(r.faltaDias)}`);
    } else {
      if (r.faltaKm !== undefined) parts.push(`faltam ${kmf(r.faltaKm)} km`);
      if (r.faltaDias !== undefined) parts.push(r.faltaKm !== undefined ? 'ou ' + quando(r.faltaDias).replace(/^em /, '') : quando(r.faltaDias));
    }
    r.txt = parts.join(' ');
    // ordem: o que vence primeiro (em dias, convertendo km pela media diaria)
    const per = kmPorDia() || 40;
    r.ord = Math.min(r.faltaKm !== undefined ? r.faltaKm / per : 1e6, r.faltaDias ?? 1e6);
    // adiado: some dos avisos ate a data escolhida (continua na lista, no fim)
    if (p.adiado && r.st !== 'ok' && daysTo(p.adiado) > 0) { r.adiado = p.adiado; r.ord += 1e7; }
    return r;
  }).sort((a, b) => a.ord - b.ord);
}
const PILL = { late: ['ba', 'atrasado'], soon: ['wa', 'em breve'], ok: ['ok', 'em dia'], sem: ['nn', 'sem registro'] };
const pill = i => i.adiado ? `<span class="cr-pill ad">⏰ ${esc(fmtD(i.adiado).slice(0, 5))}</span>` : `<span class="cr-pill ${PILL[i.st][0]}">${PILL[i.st][1]}</span>`;
const MODOS = { ambos: 'Por km e por tempo (o que vier primeiro)', km: 'Só por km', tempo: 'Só por tempo' };
// texto curto de como o item avisa ("antes de 1.000 km ou 30 dias · celular e central")
function formaTxt(p) {
  const m = p.modo || 'ambos', a = [];
  if (m !== 'tempo' && p.km) a.push(kmf(p.antKm ?? 1000) + ' km');
  if (m !== 'km' && p.meses) a.push((p.antDias ?? 30) + ' dias');
  const onde = [p.cel !== false && 'celular', p.central !== false && 'central'].filter(Boolean);
  return (a.length ? 'Avisa ' + a.join(' ou ') + ' antes' : 'Avisa no vencimento') + ' · ' + (onde.length ? onde.join(' e ') : 'só nesta tela');
}
const BAR = { late: 'var(--bad)', soon: 'var(--warn)', ok: 'var(--ok)', sem: 'transparent' };

function docsList() {
  return list(V().docs).filter(d => d.venc).map(d => ({ ...d, dias: daysTo(d.venc) })).sort((a, b) => a.dias - b.dias);
}

// ------------------------------------------------------------ desenho
function render() {
  if (!$('#t-carro')) return;
  document.dispatchEvent(new Event('carro-km'));
  const ids = Object.keys(garage);
  $('#cr-veh').innerHTML = ids.map(k => `<option value="${esc(k)}" ${k === vid ? 'selected' : ''}>🚗 ${esc(garage[k].nome || 'Meu carro')}${garage[k].placa ? ' · ' + esc(garage[k].placa) : ''}</option>`).join('') + '<option value="+">+ Adicionar outro carro</option>';
  $('#cr-veh-edit').classList.toggle('hide', !vid);
  if (!vid) {
    $('#cr-alert').innerHTML = '';
    $('#cr-manut').innerHTML = `<div class="card center"><h2>Cadastre o seu carro</h2><p class="muted">Com o nome, a placa e o km atual o app monta o plano de manutenção e começa a lembrar você das revisões, do IPVA e do licenciamento.</p><button class="primary" id="cr-first" style="width:100%">Cadastrar carro</button></div>`;
    $('#cr-first').onclick = () => formVeiculo(null);
    $('#cr-gastos').innerHTML = $('#cr-docs').innerHTML = '<p class="muted center">Cadastre o carro primeiro.</p>';
    announce();
    showSub(sub === 'consulta' ? 'consulta' : 'manut');
    return;
  }
  renderAlert(); renderManut(); renderGastos(); renderDocs();
  announce();
  $('#cr-fab').classList.toggle('hide', sub === 'consulta');
  queueSync();
}

function renderAlert() {
  const late = itens().filter(i => i.st === 'late' && !i.adiado), soon = itens().filter(i => i.st === 'soon' && !i.adiado);
  const dl = docsList().filter(d => d.dias <= 15);
  const a = [];
  if (late.length) a.push(`<b>${late.length === 1 ? esc(late[0].nome) + ' atrasado' : late.length + ' serviços atrasados'}</b>`);
  if (soon.length) a.push(`${soon.length === 1 ? esc(soon[0].nome) + ' ' + esc(soon[0].txt) : soon.length + ' serviços chegando'}`);
  dl.forEach(d => a.push(`${esc(d.nome)} ${d.dias < 0 ? 'venceu ' + quando(d.dias) : 'vence ' + quando(d.dias)}`));
  $('#cr-alert').innerHTML = a.length ? `<div class="card cr-alert ${late.length || dl.some(d => d.dias < 0) ? 'bad' : ''}">🔔 ${a.join(' · ')}</div>` : '';
}

function renderManut() {
  const k = kmNow(), v = V();
  const per = kmPorDia();
  const fonte = k.fonte === 'central' ? 'do carro' : k.fonte === 'manual' ? (k.est ? 'estimado' : 'informado') : 'não informado';
  const sub = k.fonte === 'central' ? `<div class="muted" style="font-size:12px">${k.chk && /obd|ecu/.test(k.src) ? '✓ conferido com o carro ' + kmQuando(k.chk) + ' · ' : ''}atualizado ${kmQuando(k.at) || 'ao ligar o carro'}</div>` : '';
  const its = itens();
  const servs = list(v.servicos).sort((a, b) => a.data < b.data ? 1 : -1);
  $('#cr-manut').innerHTML = `
    <div class="card cr-km"><div style="flex:1"><div class="muted">Km atual (${fonte})</div>
      <div><span class="cr-big">${k.km ? (k.est ? '~' : '') + kmf(k.km) : '—'}</span> <span class="muted">km${per ? ' · ~' + Math.round(per) + ' km/dia' : ''}</span></div>${sub}</div>
      <button class="fit" id="cr-km">Atualizar</button></div>
    <div class="card"><h2>Próximos serviços</h2>
      ${its.map(i => `<div class="cr-it" data-item="${esc(i.id)}"><div class="tx"><div class="nm">${esc(i.nome)}</div><div class="muted">${esc(i.txt)}${i.adiado ? ' · adiado até ' + fmtD(i.adiado) : ''}</div>
        <div class="cr-bar"><i style="width:${Math.round((i.ratio || 0) * 100)}%;background:${BAR[i.st]}"></i></div></div>${pill(i)}</div>`).join('') || '<p class="muted">Nenhum item no plano.</p>'}
      <button class="ghost" id="cr-plano" style="width:100%;margin-top:6px">Ajustar plano de manutenção</button></div>
    <div class="card"><h2>Histórico <span class="muted">(${servs.length})</span></h2>
      ${servs.slice(0, 5).map(s => `<div class="cr-it" data-serv="${esc(s.id)}"><div class="tx"><div class="nm">🔧 ${esc(s.desc || nomesItens(s.itens))}</div><div class="muted">${fmtD(s.data)}${s.km ? ' · ' + kmf(s.km) + ' km' : ''}${s.oficina ? ' · ' + esc(s.oficina) : ''}${s.foto ? ' · 📎' : ''}</div></div>${s.valor ? `<span class="muted">${brl(s.valor)}</span>` : ''}</div>`).join('') || '<p class="muted">Nenhum serviço registrado ainda.</p>'}
      ${servs.length > 5 ? '<button class="ghost" id="cr-hist" style="width:100%">Ver tudo</button>' : ''}</div>
    <div class="cr-actions"><button id="cr-mec">💬 Enviar ao mecânico</button><button id="cr-pdf">📄 Relatório PDF</button></div>
    <p class="muted center" style="font-size:12px">Plano inicial com intervalos comuns para o Tiida 1.8. Confira no manual do seu carro e ajuste se precisar.</p>`;
  $('#cr-km').onclick = formKm;
  $('#cr-plano').onclick = formPlano;
  $('#cr-hist') && ($('#cr-hist').onclick = histAll);
  $('#cr-mec').onclick = enviarMecanico;
  $('#cr-pdf').onclick = relatorio;
  document.querySelectorAll('[data-item]').forEach(b => b.onclick = () => formItem(b.dataset.item));
  document.querySelectorAll('[data-serv]').forEach(b => b.onclick = () => formServico(b.dataset.serv));
}
const nomesItens = ids => (ids || []).map(i => V().plano?.[i]?.nome).filter(Boolean).join(', ');

function renderGastos() {
  const gs = list(V().gastos).sort((a, b) => a.data < b.data ? 1 : -1);
  const ym = d => d.slice(0, 7);
  const now = today(), mes = ym(now);
  const meses = []; for (let i = 5; i >= 0; i--) { const d = new Date(); d.setDate(1); d.setMonth(d.getMonth() - i); meses.push(d.toISOString().slice(0, 7)); }
  const porMes = meses.map(m => gs.filter(g => ym(g.data) === m).reduce((s, g) => s + num2(g.valor), 0));
  const max = Math.max(1, ...porMes);
  const mesTotal = porMes[5];
  // custo por km nos ultimos 12 meses (sem taxas fixas, que nao dependem de rodar)
  const ano = gs.filter(g => daysTo(g.data) >= -365);
  const per = kmPorDia();
  const variavel = ano.filter(g => !['taxas', 'seguro', 'financ', 'multa'].includes(g.cat)).reduce((s, g) => s + num2(g.valor), 0);
  const diasHist = ano.length ? Math.max(30, -daysTo(ano[ano.length - 1].data)) : 0;
  const custoKm = per && diasHist ? variavel / (per * diasHist) : 0;
  // previsao: variavel anualizado + documentos com valor
  const fixo = docsList().filter(d => d.valor && d.dias <= 365).reduce((s, d) => s + num2(d.valor) * (d.rep === 'mensal' ? Math.min(12, Math.ceil((365 - Math.max(0, d.dias)) / 30.4)) : 1), 0);
  const prev = diasHist ? variavel / diasHist * 365 + fixo : 0;
  // por categoria no ano
  const cat = {}; ano.forEach(g => cat[g.cat] = (cat[g.cat] || 0) + num2(g.valor));
  const tot = Object.values(cat).reduce((a, b) => a + b, 0) || 1;
  // consumo: entre dois tanques cheios
  const cons = consumo();
  const linkedG = V().car && V().car === C.car(), tk = linkedG ? C.live()?.tank : null;
  const nf = (v, d = 0) => v === undefined || v === null ? '—' : v.toLocaleString('pt-BR', { maximumFractionDigits: d });
  $('#cr-gastos').innerHTML = `
    <button class="primary cr-tank" id="cr-tank">⛽ Enchi o tanque</button>
    ${linkedG && C.tankWait() ? `<p class="tk-wait" style="margin:0 0 12px">${esc(C.tankWait().txt)}</p>` : ''}
    ${tk && tk.active ? `<div class="card"><div class="row"><div><div class="muted">Tanque agora (central)</div><div class="cr-big">${tk.pct ?? '—'}% <small>${nf(tk.left, 1)} L</small></div></div>
      <div><div class="muted">Autonomia</div><div class="cr-big">${tk.range !== undefined ? nf(tk.range) + ' <small>km</small>' : '—'}</div></div></div>
      <p class="muted" style="margin:8px 0 0">Média da central: ${tk.avg !== undefined ? nf(tk.avg, 1) + ' km/L' : '—'}${tk.since ? ' · cheio em ' + new Date(tk.since).toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' }) : ''}</p></div>` : ''}
    <div class="card"><div class="row"><div><div class="muted">${new Date().toLocaleDateString('pt-BR', { month: 'long' }).replace(/^./, c => c.toUpperCase())}</div><div class="cr-big">${brl0(mesTotal)}</div></div>
      <div><div class="muted">Custo por km</div><div class="cr-big">${custoKm ? brl(custoKm) : '—'}</div></div></div>
      <div class="cr-bars">${meses.map((m, i) => `<div style="height:${Math.max(3, porMes[i] / max * 100)}%;${i === 5 ? 'background:var(--warn)' : ''}" title="${brl(porMes[i])}"><span>${parseD(m + '-01').toLocaleDateString('pt-BR', { month: 'short' }).replace('.', '')}</span></div>`).join('')}</div>
      <div class="cr-lg">${Object.entries(cat).sort((a, b) => b[1] - a[1]).slice(0, 5).map(([k, v]) => `<span><i style="background:${CATS[k]?.[2] || '#999'}"></i>${esc(CATS[k]?.[1] || k)} ${Math.round(v / tot * 100)}%</span>`).join('')}</div></div>
    <div class="card"><div class="row"><div><div class="muted">Consumo médio</div><div class="cr-big">${cons.media ? cons.media.toLocaleString('pt-BR', { maximumFractionDigits: 1 }) + ' <small>km/L</small>' : '—'}</div></div>
      <div><div class="muted">Previsão próximos 12 meses</div><div class="cr-big">${prev ? brl0(prev) : '—'}</div></div></div>
      ${cons.media ? '' : '<p class="muted" style="margin:8px 0 0">O consumo aparece depois de dois abastecimentos com tanque cheio e km.</p>'}</div>
    <div class="card"><h2>Lançamentos</h2>
      ${gs.slice(0, 30).map(g => `<div class="cr-it" data-g="${esc(g.id)}"><div class="tx"><div class="nm">${CATS[g.cat]?.[0] || '•'} ${g.cat === 'comb' && g.litros ? `${numDec(g.litros).toLocaleString('pt-BR')} L ${esc(g.comb || '')}` : esc(g.desc || CATS[g.cat]?.[1] || '')}</div>
        <div class="muted">${fmtD(g.data)}${g.cheio ? ' · tanque cheio' : ''}${cons.por[g.id] ? ' · ' + cons.por[g.id].toLocaleString('pt-BR', { maximumFractionDigits: 1 }) + ' km/L' : ''}${g.km ? ' · ' + kmf(g.km) + ' km' : ''}${g.foto ? ' · 📎' : ''}</div></div><b>${brl(g.valor)}</b></div>`).join('') || '<p class="muted">Nenhum gasto ainda. Toque em + Gasto.</p>'}
      ${gs.length > 30 ? `<p class="muted center">Mostrando os 30 mais recentes de ${gs.length}.</p>` : ''}</div>`;
  document.querySelectorAll('[data-g]').forEach(b => b.onclick = () => formGasto(b.dataset.g));
  $('#cr-tank').onclick = () => formGasto(null, true);
}
const num2 = v => typeof v === 'number' ? v : numDec(v);

function consumo() {
  const f = list(V().gastos).filter(g => g.cat === 'comb' && g.km && g.litros).sort((a, b) => num(a.km) - num(b.km));
  const por = {}; let kmT = 0, lT = 0, prevCheio = null, litrosDesde = 0;
  for (const g of f) {
    if (prevCheio) litrosDesde += numDec(g.litros);
    if (g.cheio) {
      if (prevCheio && litrosDesde > 0) { const d = num(g.km) - num(prevCheio.km); if (d > 0) { por[g.id] = d / litrosDesde; kmT += d; lT += litrosDesde; } }
      prevCheio = g; litrosDesde = 0;
    }
  }
  return { media: lT ? kmT / lT : 0, por };
}

function renderDocs() {
  const ds = docsList();
  const v = V();
  const fin = (v.placa || '').replace(/\W/g, '').slice(-1);
  const temLic = ds.some(d => d.tipo === 'lic');
  $('#cr-docs').innerHTML = `
    <div class="card"><h2>Vencimentos</h2>
      ${ds.map(d => `<div class="cr-it" data-d="${esc(d.id)}"><div class="tx"><div class="nm">${esc(d.nome)}</div><div class="muted">${fmtD(d.venc)}${d.valor ? ' · ' + brl(d.valor) : ''}${d.rep ? ' · ' + d.rep : ''}${d.foto ? ' · 📎' : ''}</div></div>
        <span class="cr-pill ${d.dias < 0 ? 'ba' : d.dias <= 30 ? 'wa' : 'ok'}">${d.dias < 0 ? 'venceu' : quando(d.dias)}</span></div>`).join('') || '<p class="muted">Nada cadastrado ainda.</p>'}
      ${!temLic && /\d/.test(fin) ? `<button class="ghost" id="cr-lic" style="width:100%;margin-top:6px">+ Licenciamento SP (placa final ${fin}: até ${['', '', '', '', '', '', '', 'julho', 'agosto', 'setembro', 'outubro', 'novembro', 'dezembro'][LIC_SP[fin]]})</button>` : ''}</div>
    <div class="card"><h2>Avisos</h2><p class="muted" style="margin:0">Aparecem aqui no topo da aba Carro${C.car() ? ' e na tela da central ao ligar o carro' : '. Pareie a central para ver também na tela do carro'}. ${C.inApp ? 'O app do celular também manda notificação 7 dias e 1 dia antes.' : ''}</p></div>
    <p class="muted center" style="font-size:12px">Datas do IPVA mudam todo ano: confira no site da Secretaria da Fazenda do seu estado.</p>`;
  document.querySelectorAll('[data-d]').forEach(b => b.onclick = () => formDoc(b.dataset.d));
  $('#cr-lic') && ($('#cr-lic').onclick = () => {
    const m = LIC_SP[fin]; const y = new Date().getMonth() + 1 > m ? new Date().getFullYear() + 1 : new Date().getFullYear();
    const last = new Date(y, m, 0).getDate();
    formDoc(null, { tipo: 'lic', nome: 'Licenciamento ' + y, venc: `${y}-${String(m).padStart(2, '0')}-${last}`, rep: 'anual' });
  });
}

// ------------------------------------------------------------ folha (formularios)
function sheet(html, bind) {
  $('#cr-panel').innerHTML = `<div class="cr-grab"></div>` + html;
  $('#cr-sheet').classList.remove('hide');
  document.body.style.overflow = 'hidden';
  $('#cr-panel').querySelectorAll('[data-close]').forEach(b => b.onclick = closeSheet);
  bind && bind($('#cr-panel'));
}
function closeSheet() { $('#cr-sheet').classList.add('hide'); document.body.style.overflow = ''; }
const fld = (label, inner) => `<label class="cr-f"><span>${label}</span>${inner}</label>`;
const inp = (id, val = '', extra = '') => `<input id="${id}" value="${esc(val)}" ${extra}>`;
const val = id => $('#' + id)?.value.trim() ?? '';
const fotoField = (cur) => fld('Foto da nota ou comprovante', `<div class="row"><input type="file" id="f-foto" accept="image/*"><span class="fit muted" id="f-foto-st">${cur ? '📎 já tem' : ''}</span></div>${cur ? '<button class="ghost fit" id="f-foto-ver" type="button">Ver foto</button>' : ''}`);
async function readFoto(curId) {
  const f = $('#f-foto')?.files?.[0];
  if (!f) return curId || '';
  const url = await compress(f);
  const id = curId || 'f' + Date.now().toString(36);
  await S.set(`users/${uid}/fotos/${id}`, url);
  return id;
}
function compress(file) {
  return new Promise((ok, bad) => {
    const img = new Image();
    img.onload = () => {
      const m = 1100, s = Math.min(1, m / Math.max(img.width, img.height));
      const c = document.createElement('canvas'); c.width = img.width * s; c.height = img.height * s;
      c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
      ok(c.toDataURL('image/jpeg', 0.6)); URL.revokeObjectURL(img.src);
    };
    img.onerror = bad; img.src = URL.createObjectURL(file);
  });
}
async function verFoto(id) {
  const url = await S.get(`users/${uid}/fotos/${id}`);
  if (!url) { C.toast('Foto não encontrada'); return; }
  const w = document.createElement('div'); w.className = 'cr-photo'; w.innerHTML = `<img src="${url}">`; w.onclick = () => w.remove(); document.body.appendChild(w);
}
function bindFoto(p, cur) { p.querySelector('#f-foto-ver') && (p.querySelector('#f-foto-ver').onclick = () => verFoto(cur)); }

// --- carro
function formVeiculo(id) {
  const v = id ? garage[id] : {};
  const k = id ? kmNow().km : '';
  sheet(`<h2>${id ? 'Editar carro' : 'Cadastrar carro'}</h2>
    ${fld('Nome', inp('f-nome', v.nome || (id ? '' : (C.info()?.name || 'Tiida 2012'))))}
    ${fld('Placa', inp('f-placa', v.placa || '', 'autocapitalize="characters" maxlength="8"'))}
    ${fld('Km atual (do painel)', inp('f-km', k ? kmf(k) : '', 'inputmode="numeric"'))}
    ${!id ? fld('Última revisão completa (opcional)', `<div class="row">${inp('f-rkm', '', 'inputmode="numeric" placeholder="km"')}${inp('f-rdata', '', 'type="date"')}</div>`) + '<p class="muted" style="margin:-4px 0 8px">Se souber, o app marca todos os itens do plano como feitos nessa revisão. Depois dá para ajustar item por item.</p>' : ''}
    ${C.car() ? `<label class="cr-check"><input type="checkbox" id="f-link" ${!id || v.car === C.car() ? 'checked' : ''}> Este é o carro da central pareada (o km vem dela)</label>` : ''}
    <div class="cr-btns">${id && Object.keys(garage).length > 1 ? '<button class="cr-del" id="f-del">Excluir</button>' : ''}<button data-close>Cancelar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    p.querySelector('#f-ok').onclick = async () => {
      const nome = val('f-nome') || 'Meu carro', placa = val('f-placa').toUpperCase().replace(/[^A-Z0-9]/g, ''), km = num(val('f-km'));
      const link = $('#f-link')?.checked ? C.car() : (v.car && v.car !== C.car() ? v.car : null);
      if (id) {
        await S.set(`users/${uid}/garage/${id}/nome`, nome); await S.set(`users/${uid}/garage/${id}/placa`, placa); await S.set(`users/${uid}/garage/${id}/car`, link);
        if (km && km !== k) await salvaKm(km, id);
      } else {
        const plano = {}; const rk = num(val('f-rkm')), rd = val('f-rdata');
        PLANO_TIIDA.forEach(([pid, n, kk, m, nota]) => plano[pid] = { nome: n, km: kk, meses: m, nota, on: true, ...(rk ? { lastKm: rk } : {}), ...(rd ? { lastDate: rd } : {}) });
        const nv = { nome, placa, car: link, km, kmAt: today(), plano, ...(km ? { kmTyped: { km, ms: Date.now() } } : {}) };
        const key = await S.push(`users/${uid}/garage`, nv);
        vid = key; localStorage.crVid = key;
        if (km) await S.push(`users/${uid}/garage/${key}/kmlog`, { km, t: today() });
      }
      closeSheet(); C.toast('Salvo ✓');
    };
    p.querySelector('#f-del') && (p.querySelector('#f-del').onclick = async () => {
      if (!confirm(`Excluir ${v.nome} e todo o histórico dele?`)) return;
      await S.remove(`users/${uid}/garage/${id}`); vid = null; closeSheet();
    });
  });
  if (!id && !Object.keys(garage).length) S.get(`users/${uid}/vehicle`).then(x => { if (x?.placa && !val('f-placa')) $('#f-placa').value = x.placa; }).catch(() => {});
}
// kmTyped (km + hora num valor so) diz a central que o km foi lido no painel, e nao copiado dela
async function salvaKm(km, id = vid) {
  await S.set(`users/${uid}/garage/${id}/kmTyped`, { km, ms: Date.now() });
  await S.set(`users/${uid}/garage/${id}/km`, km); await S.set(`users/${uid}/garage/${id}/kmAt`, today()); await S.set(`users/${uid}/garage/${id}/kmMs`, Date.now());
  await S.push(`users/${uid}/garage/${id}/kmlog`, { km, t: today() });
}
function formKm() {
  sheet(`<h2>Atualizar quilometragem</h2>${fld('Km que aparece no painel', inp('f-km', '', 'inputmode="numeric" autofocus'))}
    <p class="muted">${V().car && V().car === C.car() ? 'Digite igual ao painel, mesmo que a diferença seja de 1 km. A central continua a contar deste número. Se você acertar de novo depois de rodar 200 km ou mais, ela aprende a diferença e passa a contar certo.' : C.car() ? 'Dica: marque em ✎ que este é o carro da central e o km passa a vir dela.' : 'Quanto mais vezes você informa, melhor fica a estimativa dos dias que faltam.'}</p>
    <div class="cr-btns"><button data-close>Cancelar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    p.querySelector('#f-ok').onclick = async () => { const km = num(val('f-km')); if (!km) return; await salvaKm(km); closeSheet(); C.toast('Km atualizado ✓'); };
  });
}

// --- item do plano
const opts = (vals, cur, fmt) => vals.map(v => `<option value="${v}" ${+v === +cur ? 'selected' : ''}>${fmt(v)}</option>`).join('');
const ADIAR = [[1, '1 dia'], [3, '3 dias'], [15, '15 dias'], [30, '1 mês']];
function formItem(id) {
  const it = V().plano[id], st = itens().find(i => i.id === id);
  const adiado = st?.adiado;
  const modo = it.modo || 'ambos', antKm = it.antKm ?? 1000, antDias = it.antDias ?? 30;
  sheet(`<h2>${esc(it.nome)}</h2>
    <p class="muted">${esc(st?.txt || '')}${it.lastDate || it.lastKm ? `<br>Última vez: ${it.lastDate ? fmtD(it.lastDate) : ''}${it.lastKm ? ' · ' + kmf(it.lastKm) + ' km' : ''}` : ''}${it.nota ? '<br>' + esc(it.nota) : ''}</p>
    ${adiado ? `<div class="cr-adiado"><span>⏰ Adiado até <b>${fmtD(adiado)}</b>. Até lá não aparece nos avisos nem na central.</span><button class="ghost fit" id="f-desadiar">Desfazer</button></div>` : ''}
    <button class="primary" id="f-feito" style="width:100%">✔ Marcar como feito</button>
    ${st && st.st !== 'sem' ? `<div class="cr-adiar"><button id="f-adiar7">⏰ Adiar uma semana</button><button class="fit" id="f-adiar-mais">Outro prazo</button></div>
    <div class="cr-chips hide" id="f-adiar-op">${ADIAR.map(([d, t]) => `<button data-adiar="${d}">${t}</button>`).join('')}<label class="cr-chipd">Até <input type="date" id="f-adiar-data" min="${today()}"></label></div>` : ''}
    <h3 class="cr-h3">Forma de lembrete</h3>
    ${fld('Lembrar', `<select id="f-modo">${Object.entries(MODOS).map(([k, t]) => `<option value="${k}" ${k === modo ? 'selected' : ''}>${t}</option>`).join('')}</select>`)}
    <div class="row">${fld('Avisar quando faltar', `<select id="f-antkm">${opts([0, 300, 500, 1000, 2000, 3000], antKm, v => v ? kmf(v) + ' km' : 'na hora')}</select>`)}${fld('ou faltar', `<select id="f-antdias">${opts([0, 1, 3, 7, 15, 30, 60], antDias, v => v ? v + (v === 1 ? ' dia' : ' dias') : 'no dia')}</select>`)}</div>
    <div class="cr-it"><div class="tx"><div class="nm">📱 Notificação no celular</div><div class="muted">No app Car Home Celular, às 9h</div></div><label class="cr-sw"><input type="checkbox" id="f-cel" ${it.cel !== false ? 'checked' : ''}><i></i></label></div>
    <div class="cr-it"><div class="tx"><div class="nm">🚗 Aviso na tela da central</div><div class="muted">Aparece em cima dos manômetros</div></div><label class="cr-sw"><input type="checkbox" id="f-central" ${it.central !== false ? 'checked' : ''}><i></i></label></div>
    <h3 class="cr-h3">Intervalo</h3>
    <div class="row">${fld('A cada (km)', inp('f-ikm', it.km ? kmf(it.km) : '', 'inputmode="numeric" placeholder="—"'))}${fld('ou (meses)', inp('f-imes', it.meses || '', 'inputmode="numeric" placeholder="—"'))}</div>
    <h3 class="cr-h3">Última vez (se já sabe)</h3>
    <div class="row">${fld('Km', inp('f-lkm', it.lastKm ? kmf(it.lastKm) : '', 'inputmode="numeric"'))}${fld('Data', inp('f-ldata', it.lastDate || '', 'type="date"'))}</div>
    <div class="cr-btns"><button class="cr-del" id="f-off">Tirar do plano</button><button data-close>Fechar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    const q = s => p.querySelector(s);
    q('#f-feito').onclick = () => formServico(null, [id]);
    const adiar = async ate => {
      await S.set(P('plano', id, 'adiado'), ate);
      closeSheet(); C.toast(`Adiado até ${fmtD(ate)} ⏰`);
    };
    const mais = d => { const x = parseD(today()); x.setDate(x.getDate() + d); return x.toISOString().slice(0, 10); };
    q('#f-adiar7') && (q('#f-adiar7').onclick = () => adiar(mais(7)));
    q('#f-adiar-mais') && (q('#f-adiar-mais').onclick = () => q('#f-adiar-op').classList.toggle('hide'));
    p.querySelectorAll('[data-adiar]').forEach(b => b.onclick = () => adiar(mais(+b.dataset.adiar)));
    q('#f-adiar-data') && (q('#f-adiar-data').onchange = e => e.target.value > today() && adiar(e.target.value));
    q('#f-desadiar') && (q('#f-desadiar').onclick = async () => { await S.remove(P('plano', id, 'adiado')); closeSheet(); C.toast('Adiamento desfeito'); });
    q('#f-ok').onclick = async () => {
      await S.set(P('plano', id), { ...it, km: num(val('f-ikm')), meses: num(val('f-imes')), lastKm: num(val('f-lkm')) || null, lastDate: val('f-ldata') || null,
        modo: q('#f-modo').value, antKm: +q('#f-antkm').value, antDias: +q('#f-antdias').value, cel: q('#f-cel').checked, central: q('#f-central').checked });
      closeSheet(); C.toast('Salvo ✓');
    };
    q('#f-off').onclick = async () => { await S.set(P('plano', id, 'on'), false); closeSheet(); C.toast('Tirado do plano (volta em Ajustar plano)'); };
  });
}
function formPlano() {
  const pl = list(V().plano);
  sheet(`<h2>Plano de manutenção</h2><p class="muted">Ligue os itens que quer acompanhar. Toque no nome para mudar o intervalo.</p>
    ${pl.map(i => `<div class="cr-it"><div class="tx" data-pi="${esc(i.id)}"><div class="nm">${esc(i.nome)}</div><div class="muted">${[i.km && i.modo !== 'tempo' ? 'a cada ' + kmf(i.km) + ' km' : '', i.meses && i.modo !== 'km' ? i.meses + ' meses' : ''].filter(Boolean).join(' ou ')}</div><div class="muted" style="font-size:12px">🔔 ${esc(formaTxt(i))}${i.adiado && daysTo(i.adiado) > 0 ? ' · adiado até ' + fmtD(i.adiado) : ''}</div></div>
      <label class="cr-sw"><input type="checkbox" data-pon="${esc(i.id)}" ${i.on !== false ? 'checked' : ''}><i></i></label></div>`).join('')}
    <h3 class="cr-h3">Novo item</h3>
    ${fld('Nome', inp('f-nn', '', 'placeholder="Ex.: Limpeza dos bicos"'))}
    <div class="row">${fld('A cada (km)', inp('f-nkm', '', 'inputmode="numeric"'))}${fld('ou (meses)', inp('f-nmes', '', 'inputmode="numeric"'))}</div>
    <div class="cr-btns"><button data-close>Fechar</button><button class="primary" id="f-add">Adicionar item</button></div>`, p => {
    p.querySelectorAll('[data-pon]').forEach(c => c.onchange = () => S.set(P('plano', c.dataset.pon, 'on'), c.checked));
    p.querySelectorAll('[data-pi]').forEach(c => c.onclick = () => formItem(c.dataset.pi));
    p.querySelector('#f-add').onclick = async () => {
      const n = val('f-nn'); if (!n) return;
      await S.set(P('plano', 'c' + Date.now().toString(36)), { nome: n, km: num(val('f-nkm')), meses: num(val('f-nmes')), on: true });
      formPlano(); C.toast('Item adicionado ✓');
    };
  });
}

// --- servico feito
function formServico(id, pre) {
  const s = id ? V().servicos[id] : { data: today(), km: kmNow().km || '', itens: pre || [] };
  const pl = list(V().plano).filter(i => i.on !== false);
  sheet(`<h2>${id ? 'Serviço' : 'Registrar serviço'}</h2>
    ${fld('O que foi feito', `<div class="cr-chk">${pl.map(i => `<label><input type="checkbox" value="${esc(i.id)}" ${s.itens?.includes(i.id) ? 'checked' : ''}> ${esc(i.nome)}</label>`).join('')}</div>`)}
    ${fld('Descrição (opcional)', inp('f-desc', s.desc || '', 'placeholder="Ex.: óleo 5W30 sintético"'))}
    <div class="row">${fld('Data', inp('f-data', s.data, 'type="date"'))}${fld('Km', inp('f-km', s.km ? kmf(s.km) : '', 'inputmode="numeric"'))}</div>
    <div class="row">${fld('Valor (R$)', inp('f-valor', s.valor ? String(s.valor).replace('.', ',') : '', 'inputmode="decimal"'))}${fld('Oficina', inp('f-of', s.oficina || ''))}</div>
    ${fotoField(s.foto)}
    <div class="cr-btns">${id ? '<button class="cr-del" id="f-del">Excluir</button>' : ''}<button data-close>Cancelar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    bindFoto(p, s.foto);
    p.querySelector('#f-ok').onclick = async () => {
      const its = [...p.querySelectorAll('.cr-chk input:checked')].map(c => c.value);
      const desc = val('f-desc');
      if (!its.length && !desc) { C.toast('Marque o que foi feito ou escreva uma descrição'); return; }
      const ns = { data: val('f-data') || today(), km: num(val('f-km')) || null, itens: its, desc, valor: numDec(val('f-valor')) || 0, oficina: val('f-of') };
      $('#f-ok').disabled = true;
      ns.foto = await readFoto(s.foto).catch(() => s.foto || '');
      let sid = id;
      if (id) await S.set(P('servicos', id), { ...s, ...ns }); else sid = await S.push(P('servicos'), ns);
      // o plano passa a contar a partir deste servico
      for (const i of its) {
        const it = V().plano[i]; if (!it) continue;
        if (!it.lastDate || ns.data >= it.lastDate) { await S.set(P('plano', i, 'lastDate'), ns.data); if (ns.km) await S.set(P('plano', i, 'lastKm'), ns.km); }
      }
      if (ns.km && ns.km > num(V().km) && ns.km !== kmNow().km) await salvaKm(ns.km);
      // o valor entra nos gastos
      if (ns.valor) {
        const g = { data: ns.data, cat: 'manut', valor: ns.valor, desc: desc || nomesItens(its), km: ns.km, foto: ns.foto, serv: sid };
        const ex = list(V().gastos).find(x => x.serv === sid);
        if (ex) await S.set(P('gastos', ex.id), { ...ex, ...g }); else await S.push(P('gastos'), g);
      }
      closeSheet(); C.toast('Serviço salvo ✓');
    };
    p.querySelector('#f-del') && (p.querySelector('#f-del').onclick = async () => {
      if (!confirm('Excluir este serviço?')) return;
      await S.remove(P('servicos', id));
      const ex = list(V().gastos).find(x => x.serv === id); if (ex) await S.remove(P('gastos', ex.id));
      closeSheet();
    });
  });
}
function histAll() {
  const servs = list(V().servicos).sort((a, b) => a.data < b.data ? 1 : -1);
  sheet(`<h2>Histórico de serviços</h2>${servs.map(s => `<div class="cr-it" data-serv2="${esc(s.id)}"><div class="tx"><div class="nm">${esc(s.desc || nomesItens(s.itens))}</div><div class="muted">${fmtD(s.data)}${s.km ? ' · ' + kmf(s.km) + ' km' : ''}${s.oficina ? ' · ' + esc(s.oficina) : ''}</div></div>${s.valor ? `<span class="muted">${brl(s.valor)}</span>` : ''}</div>`).join('')}
    <div class="cr-btns"><button data-close>Fechar</button></div>`, p => p.querySelectorAll('[data-serv2]').forEach(b => b.onclick = () => formServico(b.dataset.serv2)));
}

// --- gasto
function formGasto(id, tanque) {
  const g = id ? V().gastos[id] : { data: today(), cat: 'comb', cheio: true, km: kmNow().km || '' };
  const linked = V().car && V().car === C.car();
  sheet(`<h2>${tanque ? '⛽ Enchi o tanque' : id ? 'Gasto' : 'Novo gasto'}</h2>
    ${tanque ? `<p class="muted" style="margin-top:-4px">${linked ? 'A central zera o tanque junto (consumo e autonomia recomeçam).' : C.car() ? 'Vai para os gastos do mês. Para a central zerar o tanque junto, marque em ✎ que este é o carro da central.' : 'Vai para os gastos do mês.'}</p>` : ''}
    ${tanque ? '<select id="f-cat" class="hide"><option value="comb" selected></option></select>' : ''}${tanque ? '' : fld('Tipo', `<select id="f-cat">${Object.entries(CATS).map(([k, c]) => `<option value="${k}" ${k === g.cat ? 'selected' : ''}>${c[0]} ${c[1]}</option>`).join('')}</select>`)}
    <div id="f-comb">
      <div class="row">${fld('Litros', inp('f-litros', g.litros ? String(g.litros).replace('.', ',') : '', 'inputmode="decimal"'))}${fld('Preço por litro', inp('f-preco', g.preco ? String(g.preco).replace('.', ',') : '', 'inputmode="decimal"'))}</div>
      <div class="row">${fld('Combustível', `<select id="f-tc">${['Gasolina', 'Etanol', 'Gasolina aditivada'].map(x => `<option ${x === g.comb ? 'selected' : ''}>${x}</option>`).join('')}</select>`)}
      <label class="cr-check" style="align-self:end"><input type="checkbox" id="f-cheio" ${g.cheio ? 'checked' : ''}> Tanque cheio</label></div>
    </div>
    ${fld(tanque ? 'Valor pago (R$)' : 'Valor total (R$)', inp('f-valor', g.valor ? String(g.valor).replace('.', ',') : '', 'inputmode="decimal"'))}
    <div class="row">${fld('Data', inp('f-data', g.data, 'type="date"'))}${fld('Km (opcional)', inp('f-km', g.km ? kmf(g.km) : '', 'inputmode="numeric"'))}</div>
    ${fld('Descrição', inp('f-desc', g.desc || ''))}
    ${fotoField(g.foto)}
    <div class="cr-btns">${id ? '<button class="cr-del" id="f-del">Excluir</button>' : ''}<button data-close>Cancelar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    bindFoto(p, g.foto);
    const upd = () => $('#f-comb').classList.toggle('hide', $('#f-cat').value !== 'comb');
    const calc = () => { const l = numDec(val('f-litros')), pr = numDec(val('f-preco')); if (l && pr) $('#f-valor').value = (l * pr).toFixed(2).replace('.', ','); };
    const calcPreco = () => { const l = numDec(val('f-litros')), v = num2(val('f-valor').replace(/\.(?=\d{3}(\D|$))/g, '')); if (l && v && !val('f-preco')) $('#f-preco').placeholder = (v / l).toFixed(2).replace('.', ',') + ' (calculado)'; };
    $('#f-cat').onchange = upd; $('#f-litros').oninput = () => { calc(); calcPreco(); }; $('#f-preco').oninput = calc; $('#f-valor').oninput = calcPreco; upd();
    p.querySelector('#f-ok').onclick = async () => {
      const cat = $('#f-cat').value, valor = numDec(val('f-valor'));
      if (!valor) { C.toast('Informe o valor'); return; }
      const ng = { data: val('f-data') || today(), cat, valor, desc: val('f-desc'), km: num(val('f-km')) || null };
      if (cat === 'comb') {
        const litros = numDec(val('f-litros')) || null;
        Object.assign(ng, { litros, preco: numDec(val('f-preco')) || (litros ? +(valor / litros).toFixed(3) : null), comb: $('#f-tc').value, cheio: $('#f-cheio').checked });
      }
      $('#f-ok').disabled = true;
      ng.foto = await readFoto(g.foto).catch(() => g.foto || '');
      let gid = id;
      if (id) await S.set(P('gastos', id), { ...g, ...ng }); else gid = await S.push(P('gastos'), ng);
      // tanque cheio novo: a central pareada zera o tanque e usa os litros para calibrar o consumo.
      // Gasto alterado: refaz o aviso que a central ainda nao recebeu, ou avisa se virou "tanque cheio" agora
      // (so o abastecimento mais novo; mexer num antigo nao pode zerar o tanque de hoje).
      const cheio = cat === 'comb' && ng.cheio, espera = !!id && C.tankWait()?.gasto === id;
      const virou = !!id && !(g.cat === 'comb' && g.cheio) && daysTo(ng.data) >= -1 && !list(V().gastos).some(x => x.id !== id && x.cat === 'comb' && x.data > ng.data);
      if (espera) C.cancelTank();
      if (cheio && linked && (!id || espera || virou)) C.sendTank({ t: 'tankfull', litros: ng.litros || 0, comb: ng.comb }, gid);
      if (ng.km && ng.km > num(V().km) && ng.km !== kmNow().km) await salvaKm(ng.km);
      closeSheet(); C.toast('Gasto salvo ✓');
    };
    p.querySelector('#f-del') && (p.querySelector('#f-del').onclick = async () => { if (!confirm('Excluir este gasto?')) return; if (C.tankWait()?.gasto === id) C.cancelTank(); await S.remove(P('gastos', id)); closeSheet(); });
  });
}

// --- documento / vencimento
function formDoc(id, pre) {
  const d = id ? V().docs[id] : { tipo: 'ipva', rep: 'anual', ...(pre || {}) };
  sheet(`<h2>${id ? esc(d.nome) : 'Novo vencimento'}</h2>
    ${fld('Tipo', `<select id="f-tipo">${Object.entries(DOCS).map(([k, x]) => `<option value="${k}" ${k === d.tipo ? 'selected' : ''}>${x[0]}</option>`).join('')}</select>`)}
    ${fld('Nome', inp('f-nome', d.nome || ''))}
    <div class="row">${fld('Vence em', inp('f-venc', d.venc || '', 'type="date"'))}${fld('Valor (R$)', inp('f-valor', d.valor ? String(d.valor).replace('.', ',') : '', 'inputmode="decimal"'))}</div>
    ${fld('Repete', `<select id="f-rep"><option value="">Não repete</option><option value="anual" ${d.rep === 'anual' ? 'selected' : ''}>Todo ano</option><option value="mensal" ${d.rep === 'mensal' ? 'selected' : ''}>Todo mês</option></select>`)}
    ${fld('Anotações', inp('f-obs', d.obs || '', 'placeholder="Ex.: apólice nº, corretora, nº de parcelas"'))}
    ${fotoField(d.foto)}
    ${id ? '<button class="primary" id="f-pago" style="width:100%;margin-bottom:8px">✔ Paguei / renovei</button>' : ''}
    <div class="cr-btns">${id ? '<button class="cr-del" id="f-del">Excluir</button>' : ''}<button data-close>Cancelar</button><button class="primary" id="f-ok">Salvar</button></div>`, p => {
    bindFoto(p, d.foto);
    $('#f-tipo').onchange = () => { const t = DOCS[$('#f-tipo').value]; if (!val('f-nome') || Object.values(DOCS).some(x => val('f-nome').startsWith(x[0]))) $('#f-nome').value = t[0]; $('#f-rep').value = t[2]; };
    if (!d.nome) $('#f-nome').value = DOCS[d.tipo][0];
    const collect = async () => ({ tipo: $('#f-tipo').value, nome: val('f-nome') || DOCS[$('#f-tipo').value][0], venc: val('f-venc'), valor: numDec(val('f-valor')) || 0, rep: $('#f-rep').value, obs: val('f-obs'), foto: await readFoto(d.foto).catch(() => d.foto || '') });
    p.querySelector('#f-ok').onclick = async () => {
      if (!val('f-venc')) { C.toast('Informe a data de vencimento'); return; }
      const nd = await collect();
      if (id) await S.set(P('docs', id), nd); else await S.push(P('docs'), nd);
      closeSheet(); C.toast('Salvo ✓');
    };
    p.querySelector('#f-pago') && (p.querySelector('#f-pago').onclick = async () => {
      const nd = await collect();
      if (nd.valor) await S.push(P('gastos'), { data: today(), cat: DOCS[nd.tipo]?.[1] || 'outro', valor: nd.valor, desc: nd.nome, foto: nd.foto });
      if (nd.rep && nd.venc) {
        nd.venc = addMonths(nd.venc, nd.rep === 'mensal' ? 1 : 12);
        nd.nome = nd.nome.replace(/\b(20\d\d)\b/, (m, y) => String(+y + 1));
        await S.set(P('docs', id), nd);
        C.toast(`Pago ✓ Próximo: ${fmtD(nd.venc)}`);
      } else { await S.remove(P('docs', id)); C.toast('Pago ✓'); }
      closeSheet();
    });
    p.querySelector('#f-del') && (p.querySelector('#f-del').onclick = async () => { if (!confirm('Excluir este vencimento?')) return; await S.remove(P('docs', id)); closeSheet(); });
  });
}

// ------------------------------------------------------------ compartilhar e relatorio
function enviarMecanico() {
  const v = V(), k = kmNow();
  const its = itens().filter(i => i.st === 'late' || i.st === 'soon');
  const txt = `${v.nome}${v.placa ? ' (' + v.placa + ')' : ''} · ${kmf(k.km)} km\nServiços para orçamento:\n` +
    (its.length ? its.map(i => `• ${i.nome} (${i.txt})`).join('\n') : itens().slice(0, 4).map(i => `• ${i.nome} (${i.txt})`).join('\n'));
  location.href = 'https://wa.me/?text=' + encodeURIComponent(txt);
}
function relatorio() {
  const v = V(), k = kmNow();
  const servs = list(v.servicos).sort((a, b) => a.data < b.data ? 1 : -1);
  const total = servs.reduce((s, x) => s + num2(x.valor), 0);
  const html = `<!DOCTYPE html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Histórico de manutenção - ${esc(v.nome)}</title>
    <style>body{font-family:system-ui,Roboto,sans-serif;color:#111;margin:28px;max-width:800px}h1{font-size:22px;margin:0}table{width:100%;border-collapse:collapse;margin-top:16px;font-size:14px}th,td{text-align:left;padding:8px 6px;border-bottom:1px solid #ddd;vertical-align:top}th{background:#f3f5f7}.m{color:#555;font-size:13px}.r{text-align:right}@media print{.np{display:none}}</style></head><body>
    <button class="np" onclick="print()" style="float:right;padding:10px 16px;font-size:15px">Salvar em PDF / imprimir</button>
    <h1>Histórico de manutenção</h1><p class="m">${esc(v.nome)}${v.placa ? ' · placa ' + esc(v.placa) : ''} · ${kmf(k.km)} km · gerado em ${new Date().toLocaleDateString('pt-BR')} pelo Car Home</p>
    <table><tr><th>Data</th><th>Km</th><th>Serviço</th><th>Oficina</th><th class="r">Valor</th></tr>
    ${servs.map(s => `<tr><td>${fmtD(s.data)}</td><td>${s.km ? kmf(s.km) : ''}</td><td>${esc(s.desc || '')}${s.itens?.length ? `<div class="m">${esc(nomesItens(s.itens))}</div>` : ''}</td><td>${esc(s.oficina || '')}</td><td class="r">${s.valor ? brl(s.valor) : ''}</td></tr>`).join('')}
    <tr><th colspan="4">Total</th><th class="r">${brl(total)}</th></tr></table>
    <h2 style="font-size:17px;margin-top:24px">Situação do plano</h2><table><tr><th>Item</th><th>Última vez</th><th>Situação</th></tr>
    ${itens().map(i => `<tr><td>${esc(i.nome)}</td><td>${i.lastDate ? fmtD(i.lastDate) : ''}${i.lastKm ? ' · ' + kmf(i.lastKm) + ' km' : ''}</td><td>${PILL[i.st][1]} · ${esc(i.txt)}</td></tr>`).join('')}</table></body></html>`;
  if (C.inApp && window.CarHomeApp?.printHtml) { window.CarHomeApp.printHtml(html, 'Manutencao-' + (v.placa || 'carro')); return; }
  const w = window.open('', '_blank');
  if (w) { w.document.write(html); w.document.close(); setTimeout(() => { try { w.print(); } catch {} }, 400); }
  else C.toast('Atualize o app do celular para gerar o PDF');
}

// ------------------------------------------------------------ central e notificacoes
// Manda um resumo para a central (aviso ao ligar o carro) e agenda notificacoes no app do celular.
function queueSync() { clearTimeout(syncT); syncT = setTimeout(sync, 1500); }
function sync() {
  if (!vid) return;
  const v = V();
  const its = itens().filter(i => i.st !== 'sem' && i.central !== false && !i.adiado).slice(0, 8).map(i => { const k = i.modo !== 'tempo', t = i.modo !== 'km';
    return { id: i.id, n: i.nome, st: i.st, t: i.txt, km: i.faltaKm ?? null, d: i.faltaDias ?? null, lk: k && i.lastKm || null, ik: k && i.km || null, ld: t && i.lastDate || null, im: t && i.meses || null }; });
  const docs = docsList().slice(0, 6).map(d => ({ n: d.nome, v: d.venc }));
  const linked = v.car && v.car === C.car();
  const payload = JSON.stringify({ its, docs, km: num(v.km), kmAt: v.kmAt || null, ...(v.kmTyped ? { typed: v.kmTyped } : {}) });
  if (linked && payload !== lastSync) { lastSync = payload; C.sendLater({ t: 'manut', ...JSON.parse(payload) }, 'manut').catch(() => { lastSync = ''; }); }
  // 9.0: a central manda o km toda vez que o carro liga; o carro salvo na conta acompanha sempre
  // (menos quando o km foi digitado no celular depois dessa leitura: ai vale o digitado)
  const o = linked ? odoCentral() : null;
  if (o && Math.round(o.km) !== num(v.km) && (o.at || 0) > num(v.kmMs) && (o.km > num(v.km) || o.at)) {
    S.set(P('km'), Math.round(o.km)); S.set(P('kmAt'), today()); S.set(P('kmMs'), o.at || Date.now());
  }
  // notificacoes do app do celular (7 e 1 dia antes; para km usa a media diaria)
  if (window.CarHomeApp?.schedule) {
    const per = kmPorDia() || 40, out = [];
    itens().forEach(i => {
      if (i.st === 'sem' || i.cel === false) return;
      if (i.adiado) { out.push({ title: '🔧 ' + i.nome, text: 'Adiado até ' + fmtD(i.adiado) + ' · ' + i.txt, days: daysTo(i.adiado) }); return; }
      const d = Math.min(i.faltaDias ?? 1e6, i.faltaKm !== undefined ? Math.floor(i.faltaKm / per) : 1e6); if (d < 1e5) out.push({ title: '🔧 ' + i.nome, text: i.txt, days: d }); });
    docsList().forEach(d => out.push({ title: '📄 ' + d.nome, text: 'Vence em ' + fmtD(d.venc), days: d.dias }));
    try { window.CarHomeApp.schedule(JSON.stringify(out)); } catch {}
  }
}
