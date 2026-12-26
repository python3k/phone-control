// Checks listenLine() in client/pcphone.js without running the client: node test/client/listen-vision-check.js
const fs = require('fs');
const os = require('os');
const path = require('path');
const source = fs.readFileSync(path.join(__dirname, '..', '..', 'client', 'pcphone.js'), 'utf8');
const start = source.indexOf('// The line pcphone listen prints for one event');
const end = source.indexOf('\nfunction visionAnswerCommand(');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'vision-'));
const listenLine = new Function('require', 'VISION_DIR', 'VISION_KEEP', source.slice(start, end) + '\nreturn listenLine;')(require, dir, 3);
let failures = 0;
const check = (name, ok) => { if (!ok) { failures++; console.log('FAIL ' + name); } };
const jpeg = Buffer.from('fake jpeg').toString('base64');

check('typed phrase', listenLine({ event: 'phrase', text: 'hi', typed: true, id: 1 }) === '[typed] hi');
check('thread phrase', listenLine({ event: 'phrase', text: 'hi', typed: true, thread: 9, id: 1 }) === '[typed] [thread:9] hi');
check('queued typed turn', listenLine({ event: 'phrase', text: 'hi', typed: true, id: 3, queued_at: '2026-12-26 14:05' }) === '[queued at 2026-12-26 14:05] [typed] hi');
check('queued thread turn', listenLine({ event: 'phrase', text: 'hi', typed: true, thread: 9, id: 4, queued_at: '2026-12-26 14:05' }) === '[queued at 2026-12-26 14:05] [typed] [thread:9] hi');
check('queued spoken turn', listenLine({ event: 'phrase', text: 'hi', id: 5, queued_at: '2026-12-26 14:05' }) === '[queued at 2026-12-26 14:05] hi');
check('listen --once takes one phrase only', source.includes('if (once && phraseTaken) {'));
check('rename', listenLine({ event: 'session_renamed', name: 'X' }) === '[conversation renamed by the user: X]');
check('other events print nothing', listenLine({ event: 'state' }) === null);

const item = { event: 'vision_item', id: 7, kind: 'interval', translate: false, waiting: 2, rules: 'r', jpeg, width: 960, height: 1280,
  known: [{ id: 3, label: 'cup', kind: 'object', box: { x: 0.1, y: 0.2, w: 0.3, h: 0.4 } }] };
const line = listenLine(item);
check('vision line prefix', line.startsWith('[vision] {'));
check('one compact line', !line.includes('\n') && !line.includes(': '));
const parsed = JSON.parse(line.slice('[vision] '.length));
check('fields', parsed.id === 7 && parsed.kind === 'interval' && parsed.width === 960 && parsed.height === 1280 && parsed.waiting === 2
  && parsed.translate === false && parsed.rules === 'r' && parsed.known.length === 1);
check('no picture bytes in the line', parsed.jpeg === undefined && !line.includes(jpeg));
check('picture written to the file', parsed.file === path.join(dir, 'item-7.jpg') && fs.readFileSync(parsed.file, 'utf8') === 'fake jpeg');

const translate = JSON.parse(listenLine({ event: 'vision_item', id: 8, kind: 'translate', translate: true, target: 'en', waiting: 0,
  texts: [{ id: 4, label: 'menu', kind: 'text', text: 'CARTE' }], rules: 'r' }).slice('[vision] '.length));
check('translate item: texts and target, no file', translate.texts.length === 1 && translate.target === 'en' && translate.file === undefined);

for (const id of [9, 10, 11, 12]) {
  listenLine({ event: 'vision_item', id, kind: 'snapshot', jpeg, width: 1, height: 1 });
}
check('only the newest three pictures kept', JSON.stringify(fs.readdirSync(dir).sort()) === JSON.stringify(['item-10.jpg', 'item-11.jpg', 'item-12.jpg']));

// After an app restart the numbering starts again: leftovers with higher numbers but older files must go first.
for (const name of fs.readdirSync(dir)) {
  const old = new Date(Date.now() - 3600 * 1000);
  fs.utimesSync(path.join(dir, name), old, old);
}
listenLine({ event: 'vision_item', id: 1, kind: 'snapshot', jpeg, width: 1, height: 1 });
check('after a restart the new picture 1 is kept, the oldest leftover removed',
  JSON.stringify(fs.readdirSync(dir).sort()) === JSON.stringify(['item-1.jpg', 'item-11.jpg', 'item-12.jpg']));

check('listen asks for vision items, not with --once', source.includes("socket.write(once ? 'take\\n' : 'take\\nvision-listen\\n');"));
check('no separate vision-watch or vision-next', !source.includes('vision-watch') && !source.includes('vision-next'));
fs.rmSync(dir, { recursive: true, force: true });
console.log('listen-vision-check failures ' + failures);
process.exit(failures ? 1 : 0);
