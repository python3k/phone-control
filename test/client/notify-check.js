// Runs pcphone notify against a fake app on a free port and checks what it sends: node test/client/notify-check.js
const fs = require('fs');
const net = require('net');
const os = require('os');
const path = require('path');
const { spawn } = require('child_process');

const client = path.join(__dirname, '..', '..', 'client', 'pcphone.js');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'notify-'));
const tokenFile = path.join(dir, 'token');
fs.writeFileSync(tokenFile, 'test-token\n');
let failures = 0;
const check = (name, ok) => { if (!ok) { failures++; console.log('FAIL ' + name); } };

function run(port, args, stdin, answer) {
  return new Promise((resolve) => {
    let request = null;
    const server = net.createServer((socket) => {
      let buffer = '';
      socket.on('data', (chunk) => {
        buffer += chunk;
        for (const line of buffer.split('\n').slice(0, -1)) {
          if (line.startsWith('auth ')) {
            socket.write('{"event":"auth","ok":true}\n');
          } else if (line.startsWith('notify ')) {
            request = JSON.parse(Buffer.from(line.slice('notify '.length), 'base64').toString('utf8'));
            socket.write(JSON.stringify(answer) + '\n');
          }
        }
        buffer = buffer.slice(buffer.lastIndexOf('\n') + 1);
      });
    });
    server.listen(port, '127.0.0.1', () => {
      const env = Object.assign({}, process.env, { PCPHONE_PORT: String(server.address().port), PCPHONE_TOKEN_FILE: tokenFile });
      delete env.CLAUDE_CODE_SESSION_ID;
      const child = spawn(process.execPath, [client, 'notify', ...args], { env });
      let out = '';
      child.stdout.on('data', (chunk) => { out += chunk; });
      child.stdin.end(stdin || '');
      child.on('exit', (code) => {
        server.close();
        resolve({ code, out, request });
      });
    });
  });
}

(async () => {
  const shown = { event: 'notify', ok: true, op: 'show', tag: 'login' };
  let result = await run(0, ['IBKR login needed', 'Log', 'in', '--tag', 'login'], '', shown);
  check('title sent', result.request && result.request.title === 'IBKR login needed');
  check('the words after the title are the text', result.request && result.request.text === 'Log in');
  check('tag sent, no priority', result.request && result.request.tag === 'login' && result.request.priority === undefined);
  check('ok exits 0', result.code === 0);
  check('prints the answer as one JSON line', JSON.parse(result.out.trim()).op === 'show');

  result = await run(0, ['Title', '-', '--session', 'ibkr'], 'from stdin\n\n', shown);
  check('- reads the text from stdin', result.request && result.request.text === 'from stdin');
  check('session sent', result.request && result.request.session === 'ibkr');

  result = await run(0, ['--clear', 'login'], '', { event: 'notify', ok: true, op: 'clear', cleared: true });
  check('clear sends only the key', result.request && result.request.clear === 'login' && result.request.title === undefined);

  result = await run(0, ['T', 'X'], '', { event: 'notify', ok: false, message: 'too many alerts' });
  check('a refusal exits 1', result.code === 1);
  check('and prints the reason', result.out.includes('too many alerts'));

  result = await run(0, ['T', 'X', '--priority', 'high'], '', shown);
  check('--priority is refused before connecting', result.code === 1 && result.request === null);

  fs.rmSync(dir, { recursive: true, force: true });
  console.log('notify-check failures ' + failures);
  process.exit(failures ? 1 : 0);
})();
