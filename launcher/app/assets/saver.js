// Now playing, idle: what's playing, in place of the word clock or the dim while music plays behind Home.
// The home page owns idle, keys and settings; this only draws.
//   Saver.show(n, quick) / Saver.hide(handover) / Saver.active
//   Saver.update(n)  what's playing, as Home's nowPlaying() gets it (null when nothing is)
//   Saver.set({style, shuffle, time})  style: 'notes' | 'wash' | 'spin' | 'shuffle'
//                                     shuffle: 'show' | 'song' | 'hour' | 'day' (when style is 'shuffle')
//                                     time: () => the clock's text
// Burn-in: each new song moves everything to the other side, a long one moves every ten minutes anyway,
// and the room drifts a few px a minute. The progress line runs on by itself, so a song costs no work.
(() => {
const STYLES = ['notes','wash','spin'];
// Wash when the cover gives nothing to go on: Home's own warm greys
const WARM = ['rgb(120 72 34)','rgb(72 48 36)','rgb(112 86 52)'];

const el = document.createElement('div');
el.id = 'saver';
el.innerHTML = `<div class="sv"><div class="wash"><i></i><i></i><i></i><div class="vign"></div></div><div class="room">
  <div class="disc"><div class="label"><img alt=""></div></div>
  <div class="txt"><div class="side"><img alt=""></div><div class="col"><div class="src"><div class="stamp"><img alt=""></div><span></span></div>
    <div class="ttl"></div><div class="who"></div><div class="alb"></div><div class="bar"><i></i></div></div></div>
  <div class="clk"></div></div></div>`;
document.body.appendChild(el);
const $ = s => el.querySelector(s);
const room = $('.room'), fill = $('.bar i'), blobs = [...el.querySelectorAll('.wash i')], imgs = [...el.querySelectorAll('.room img')];

let on = false, now = null, style = 'notes', flip = Math.random() < .5, swapN = 0;
let swapT, upT, hideT, outT, moveT, clkT, driftT;
let opts = {style:'notes', shuffle:'show', time:() => ''};
const sameSong = (a, b) => a && b && a.title === b.title && a.artist === b.artist;

// Shuffle: a new look each time it shows, each song, or once an hour or a day (on the hour, at midnight).
// The last look is remembered, so the next is always a different one.
const load = () => { try{ return JSON.parse(localStorage.saver) || {} }catch(e){ return {} } };
const keep = (s, until = 0) => { try{ localStorage.saver = JSON.stringify({style:s, until}) }catch(e){} return s; };
function pick(reason){
  if(opts.style !== 'shuffle') return STYLES.includes(opts.style) ? opts.style : 'notes';
  const m = opts.shuffle, last = load();
  const other = () => { const c = STYLES.filter(s => s !== last.style); return c[Math.floor(Math.random() * c.length)]; };
  if(m === 'show') return reason === 'show' ? keep(other()) : style;
  if(m === 'song') return keep(other());
  if(Date.now() < last.until && STYLES.includes(last.style)) return last.style;
  const d = new Date();
  m === 'hour' ? d.setHours(d.getHours() + 1, 0, 0, 0) : d.setHours(24, 0, 0, 0);
  return keep(other(), d.getTime());
}

function render(n){
  STYLES.forEach(s => el.classList.toggle(s, s === style));
  el.classList.toggle('flip', flip);
  el.classList.toggle('paused', !n.playing);
  el.classList.toggle('long', n.title.length > 22);
  el.classList.toggle('noart', !n.art);
  $('.src span').textContent = (n.playing ? '' : 'Paused · ') + n.app;
  $('.ttl').textContent = n.title;
  $('.who').textContent = n.artist;
  $('.alb').textContent = n.album && n.album !== n.title ? n.album : '';
  imgs.forEach(i => { i.hidden = !n.art; if(n.art && i.getAttribute('src') !== n.art) i.src = n.art; });
  bar(n); clock(); align();
  if(style === 'wash') wash(n);
}
function bar(n){
  fill.parentNode.style.visibility = n.duration ? '' : 'hidden';
  if(!n.duration) return;
  const pos = Math.min(n.duration, n.position + (n.playing ? (Date.now() - n.at) * n.speed : 0));
  fill.style.transition = 'none'; fill.style.transform = `scaleX(${pos / n.duration})`; fill.offsetWidth;
  if(n.playing && n.speed > 0){ fill.style.transition = `transform ${(n.duration - pos) / n.speed}ms linear`; fill.style.transform = 'scaleX(1)'; }
}
const clock = () => $('.clk').textContent = opts.time();
// Liner notes: the clock sits on the artist's line, wherever the title's lines put it.
// Wash: the cover is as tall as the title and artist together.
function align(){
  const clk = $('.clk'), side = $('.side');
  clk.style.top = style === 'notes' ? $('.who').getBoundingClientRect().top - room.getBoundingClientRect().top + 'px' : '';
  side.style.width = style === 'wash' ? $('.col').offsetHeight + 'px' : '';
}

// the old song fades, everything moves to the other side, and the latest of what's playing fades up there;
// reason 'song' or 'show' may also change the look (shuffle), the ten-minute move never does
function swap(reason){
  const k = ++swapN;
  el.classList.add('out');
  clearTimeout(swapT);
  swapT = setTimeout(() => {
    if(k !== swapN || !now) return;
    if(reason) style = pick(reason);
    flip = !flip; render(now);
    el.classList.remove('out');
  }, 650);
}
function moves(){ clearInterval(moveT); moveT = setInterval(() => swap(null), 10 * 60000); }

// Wash: the cover's three strongest colours, brought to the same low brightness so none glares
let washArt;
function wash(n){
  if(n.art === washArt) return;
  const art = washArt = n.art;
  (art ? colours(art) : Promise.resolve(WARM)).then(cs => { if(art === washArt) blobs.forEach((b, i) => paint(b, cs[i])); });
}
function paint(blob, c){
  const old = [...blob.children], layer = document.createElement('b');
  layer.style.background = `radial-gradient(closest-side, ${c}, transparent)`;
  blob.append(layer);
  requestAnimationFrame(() => requestAnimationFrame(() => {
    layer.classList.add('on'); old.forEach(o => o.classList.remove('on'));
    setTimeout(() => old.forEach(o => o.remove()), 3200);
  }));
}
function colours(src){
  return new Promise(done => {
    const img = new Image();
    img.onerror = () => done(WARM);
    img.onload = () => {
      try{
        const c = document.createElement('canvas'); c.width = c.height = 24;
        const g = c.getContext('2d'); g.drawImage(img, 0, 0, 24, 24);
        const px = g.getImageData(0, 0, 24, 24).data, hues = [];
        // twelve hue buckets, counting colourful pixels more than grey ones; near-black is ignored
        for(let i = 0; i < px.length; i += 4){
          const [r, gr, b] = [px[i], px[i+1], px[i+2]], max = Math.max(r, gr, b), min = Math.min(r, gr, b);
          if(max < 30) continue;
          const sat = (max - min) / max;
          let h = 0;
          if(max !== min) h = max === r ? (gr - b) / (max - min) : max === gr ? 2 + (b - r) / (max - min) : 4 + (r - gr) / (max - min);
          const k = sat < .15 ? 12 : Math.floor(((h + 6) % 6) * 2), w = .2 + sat;
          const o = hues[k] = hues[k] || {r:0, g:0, b:0, w:0};
          o.r += r * w; o.g += gr * w; o.b += b * w; o.w += w;
        }
        const top = hues.filter(Boolean).sort((a, b) => b.w - a.w).slice(0, 3);
        if(!top.length) return done(WARM);
        while(top.length < 3) top.push({...top[0], r:top[0].r * .6, g:top[0].g * .6, b:top[0].b * .6});
        done(top.map(o => {
          const rgb = [o.r / o.w, o.g / o.w, o.b / o.w], k = 150 / Math.max(...rgb, 1);
          return `rgb(${rgb.map(v => Math.round(v * k)).join(' ')})`;
        }));
      }catch(e){ done(WARM); }
    };
    img.src = src;
  });
}

function show(n, quick){
  if(on || !(n = n || now)) return;
  on = true; now = n;
  clearTimeout(hideT); clearTimeout(outT); swapN++;
  el.classList.remove('out', 'up');
  el.classList.toggle('quick', !!quick);
  style = pick('show'); render(now);
  document.body.classList.remove('svout');
  document.body.classList.add('saver');
  upT = setTimeout(() => el.classList.add('up'), 3300);
  clkT = setInterval(clock, 5000);
  driftT = setInterval(() => room.style.transform = `translate(${Math.round(Math.random()*24-12)}px,${Math.round(Math.random()*24-12)}px)`, 60000);
  moves();
}
// handover: the word clock or the dim is taking over; the room goes, and the dark holds until what's
// coming has covered Home again. Otherwise (a key) Home comes back as soon as the room has cleared.
function hide(handover){
  if(!on && !hideT) return;
  const was = on;
  on = false; swapN++;
  [swapT, upT, hideT].forEach(clearTimeout); [moveT, clkT, driftT].forEach(clearInterval);
  hideT = null;
  if(handover && was){
    el.classList.add('out');
    hideT = setTimeout(() => { hideT = null; document.body.classList.remove('saver'); el.classList.remove('out', 'up'); }, 1300);
    return;
  }
  el.classList.remove('up', 'quick');
  document.body.classList.remove('saver');
  document.body.classList.add('svout'); clearTimeout(outT); outT = setTimeout(() => document.body.classList.remove('svout'), 700);
}
function update(n){
  const was = now; now = n;
  if(!on || !n) return;
  if(!sameSong(was, n)){ swap('song'); moves(); return; }
  if(!el.classList.contains('out')) render(n); // mid-swap, the swap shows the latest when it lands
}
function set(o){ Object.assign(opts, o); }

window.Saver = {show, hide, update, set, get active(){ return on; }};
})();
