// Checks the pcphone npc subcommand in client/pcphone.js: node test/client/npc-check.js
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');
const client = path.join(__dirname, '..', '..', 'client', 'pcphone.js');
const source = fs.readFileSync(client, 'utf8');
let failures = 0;
const check = (name, ok) => { if (!ok) { failures++; console.log('FAIL ' + name); } };

check('usage lists npc', source.includes("'pcphone npc status|clear|height M|hide N|show N "));
check('dispatched', source.includes("} else if (command === 'npc') {\n  npcCommand();"));
check('prints only the npc answer', source.includes("if (event.event === 'npc') {"));
check('sends one npc line', source.includes("socket.write(['npc', choice]"));
const run = (args) => spawnSync(process.execPath, [client].concat(args), { encoding: 'utf8', timeout: 5000 });
const wrong = run(['npc', 'go']);
check('an unknown choice fails without connecting', wrong.status === 1 && wrong.stderr.trim() === 'pcphone npc status|clear|height M|hide N|show N');
const noHeight = run(['npc', 'height']);
check('height needs a number', noHeight.status === 1 && noHeight.stderr.trim() === 'pcphone npc status|clear|height M|hide N|show N');
const badHeight = run(['npc', 'height', 'tall']);
check('height must be a number', badHeight.status === 1);
const noId = run(['npc', 'hide']);
check('hide needs a figure id', noId.status === 1 && noId.stderr.trim() === 'pcphone npc status|clear|height M|hide N|show N');
const badId = run(['npc', 'show', 'two']);
check('show needs a whole number', badId.status === 1);
check('hide and show send their id', source.includes("choice === 'height' || figure ? [rest[1]] : []"));
const help = run([]);
check('help shows npc', help.stderr.includes('pcphone npc status|clear|height M|hide N|show N'));

console.log('npc-check: ' + (failures === 0 ? 'ok' : failures + ' failures'));
process.exit(failures === 0 ? 0 : 1);
