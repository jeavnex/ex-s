const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {parseHTML} = require('linkedom');
const source = fs.readFileSync('app/src/main/assets/player-menu.js', 'utf8');
const top = {};
top.window = top.top = top;
vm.runInNewContext(source, top);
const fixture = html => parseHTML('<html><body>' + html + '</body></html>').document;
const read = (handle, id = 1) => handle({op:'list', id}).groups;
const choose = (handle, group, item, id = 1) => handle({op:'choose', id, group, item}).applied;

const hd = fixture('<div class="dropdown_2c1"><div class="item_2mH active_1Rh">Первый</div><div class="item_2mH blocked_2U9">Недоступен</div><div class="item_2mH">Второй</div></div>');
const hdMenu = top.EXSMenu(hd);
let clicks = 0;
hd.querySelector('.dropdown_2c1').lastChild.addEventListener('click', () => clicks++);
const tracks = read(hdMenu)[0];
assert.equal(tracks.labels.join(','), 'Первый,Второй');
assert.equal(tracks.name,'Озвучка');
assert.equal(tracks.current,0);
assert.equal(clicks,0);
assert.equal(choose(hdMenu,0,1),true);
assert.equal(clicks,1);
assert.equal(choose(hdMenu,0,1),false);

const ua = fixture('<select id="voice" style="display:none"><option selected>UA</option><option>EN</option></select><div class="nice-select"></div>');
const select = ua.querySelector('select');
let changes = 0;
select.addEventListener('change', () => changes++);
const uaMenu = top.EXSMenu(ua);
assert.equal(read(uaMenu)[0].labels.length,2);
assert.equal(choose(uaMenu,0,1), true);
assert.equal(select.selectedIndex,1);
assert.equal(changes,1);

const four = fixture('<div class="select" data-select="seasonType1"><button class="select__drop-item">Сезон 1</button><button class="select__drop-item">Сезон 2</button></div><div class="select" data-select="episodeType1"><button class="select__drop-item active">Серия 1</button></div>');
const fourMenu = top.EXSMenu(four);
four.querySelectorAll('button')[1].addEventListener('click', () => {
  four.querySelector('[data-select="episodeType1"]').innerHTML = '<button class="select__drop-item">Серия 12</button>';
});
assert.equal(read(fourMenu)[0].name, 'Сезон');
assert.ok(choose(fourMenu,0,1));
assert.equal(read(fourMenu,2)[1].labels[0], 'Серия 12');
four.querySelector('[data-select="episodeType1"]').lastChild.textContent = 'Серия 13';
assert.equal(choose(fourMenu,1,0,2),false);

let listener;
const messages = [];
const parent = {postMessage: m => messages.push(m)};
const context = {top:parent, parent, document:four, addEventListener:(name,f)=>{listener=f;}};
context.window=context;
vm.runInNewContext(source,context);
const request = {source: parent, origin:'https://ex-fs.net', data:{exsMenu:{op:'list',id:33}}};
listener({...request,source:{}});
listener({...request,origin:'https://invalid.example'});
assert.equal(messages.length,0);
listener(request);
assert.equal(messages[0].exsMenuResult.groups[1].name,'Серия');
console.log('HD, 4K and UA selectors, stale choices and frame isolation: OK');
