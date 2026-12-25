// Checks the pcphone arprobe subcommand in client/pcphone.js: node test/client/arprobe-check.js
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');
const client = path.join(__dirname, '..', '..', 'client', 'pcphone.js');
const source = fs.readFileSync(client, 'utf8');
let failures = 0;
const check = (name, ok) => { if (!ok) { failures++; console.log('FAIL ' + name); } };

check('usage lists arprobe', source.includes("'pcphone arprobe start|stop|status "));
check('dispatched', source.includes("} else if (command === 'arprobe') {\n  arprobeCommand();"));
check('sends one arprobe line', source.includes("socket.write('arprobe ' + choice + '\\n');"));
check('prints only the arprobe answer', source.includes("if (event.event === 'arprobe') {"));
const wrong = spawnSync(process.execPath, [client, 'arprobe', 'go'], { encoding: 'utf8', timeout: 5000 });
check('an unknown choice fails without connecting', wrong.status === 1 && wrong.stderr.trim() === 'pcphone arprobe start|stop|status');
const help = spawnSync(process.execPath, [client], { encoding: 'utf8', timeout: 5000 });
check('help shows arprobe', help.stderr.includes('pcphone arprobe start|stop|status'));

console.log('arprobe-check: ' + (failures === 0 ? 'ok' : failures + ' failures'));
process.exit(failures === 0 ? 0 : 1);
