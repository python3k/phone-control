// Checks images in pcphone say and edit (client/pcphone.js) against a stand-in app: node test/client/chat-images-check.js
const fs = require('fs');
const os = require('os');
const net = require('net');
const path = require('path');
const { spawn } = require('child_process');
const client = path.join(__dirname, '..', '..', 'client', 'pcphone.js');
let failures = 0;
const check = (name, ok) => { if (!ok) { failures++; console.log('FAIL ' + name); } };

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'pcphone-images-'));
const token = path.join(dir, 'token');
fs.writeFileSync(token, 'test-token\n');
const png = (size, seed) => {
  const bytes = Buffer.alloc(Math.max(8, size), seed);
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 13, 10, 26, 10]).copy(bytes);
  return bytes;
};
const file = (name, bytes) => { const where = path.join(dir, name); fs.writeFileSync(where, bytes); return where; };
const big = file('big.png', png(100000, 7));
const small = file('small.jpg', Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), Buffer.alloc(50, 1)]));
const webp = file('pic.webp', Buffer.concat([Buffer.from('RIFF'), Buffer.alloc(4), Buffer.from('WEBPVP8 ')]));
const gif = file('anim.gif', Buffer.from('GIF89a......'));
const huge = file('huge.png', png(8 * 1024 * 1024 + 1, 2));
const half1 = file('half1.png', png(5 * 1024 * 1024, 3));
const half2 = file('half2.png', png(5 * 1024 * 1024, 4));
const five = [1, 2, 3, 4, 5].map((n) => file('n' + n + '.png', png(20, n)));
const ring = Array.from({ length: 49 }, (unused, n) => file('view-' + n + '.png', png(30, n + 10)));
const sixes = [1, 2, 3, 4].map((n) => file('six' + n + '.png', png(6 * 1024 * 1024, n + 60)));
const glbBytes = Buffer.concat([Buffer.from('glTF'), Buffer.alloc(120000, 5)]);
const glb = file('figure.glb', glbBytes);
const ply = file('splat.ply', Buffer.from('ply\nformat binary_little_endian 1.0\nend_header\n'));
const obj = file('cube.obj', Buffer.from('# cube\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n'));
const fakeGlb = file('fake.glb', png(40, 9));
const fakeObj = file('fake.obj', Buffer.from([0, 1, 2, 3]));
const hugeGlb = file('huge.glb', Buffer.concat([Buffer.from('glTF'), Buffer.alloc(64 * 1024 * 1024 + 1, 1)]));
const views = (paths, title) => '```views\n' + (title ? 'title: ' + title + '\n' : '') + paths.map((where, n) => '![' + n * 15 + '°](' + where + ')').join('\n') + '\n```';

let connections = [];
const server = net.createServer((socket) => {
  const seen = { lines: [] };
  connections.push(seen);
  let buffer = '';
  socket.setEncoding('utf8');
  socket.on('data', (chunk) => {
    buffer += chunk;
    let newline = buffer.indexOf('\n');
    while (newline !== -1) {
      const line = buffer.slice(0, newline);
      buffer = buffer.slice(newline + 1);
      seen.lines.push(line);
      if (line.startsWith('say-rich ')) {
        socket.write('{"event":"auth","ok":true}\n{"event":"said","id":7}\n{"event":"not_spoken","reason":"sound_off"}\n');
      }
      if (line.startsWith('edit ')) {
        socket.write('{"event":"auth","ok":true}\n{"event":"edited","id":5,"changed":true}\n');
      }
      newline = buffer.indexOf('\n');
    }
  });
  socket.on('error', () => {});
});

const run = (args, port) => new Promise((resolve) => {
  const env = Object.assign({}, process.env, { PCPHONE_PORT: String(port), PCPHONE_TOKEN_FILE: token });
  delete env.CLAUDE_CODE_SESSION_ID;
  const child = spawn(process.execPath, [client].concat(args), { env, cwd: dir });
  let stdout = '';
  let stderr = '';
  child.stdout.on('data', (data) => { stdout += data; });
  child.stderr.on('data', (data) => { stderr += data; });
  const timer = setTimeout(() => child.kill(), 15000);
  child.on('close', (status) => { clearTimeout(timer); resolve({ status, stdout, stderr }); });
});

// The images a connection sent, in order, and the decoded JSON of its message line.
const decode = (seen) => {
  const images = [];
  const models = [];
  let current = [];
  let currentModel = [];
  let payload = null;
  for (const line of seen.lines) {
    if (line.startsWith('model-chunk ')) {
      currentModel.push(Buffer.from(line.slice('model-chunk '.length), 'base64'));
      check('each model chunk line fits the app limit', line.length - 'model-chunk '.length <= 64 * 1024);
    } else if (line === 'model-end') {
      models.push(Buffer.concat(currentModel));
      currentModel = [];
    } else if (line.startsWith('image-chunk ')) {
      current.push(Buffer.from(line.slice('image-chunk '.length), 'base64'));
      check('each chunk line fits the app limit', line.length - 'image-chunk '.length <= 64 * 1024);
    } else if (line === 'image-end') {
      images.push(Buffer.concat(current));
      current = [];
    } else if (line.startsWith('say-rich ')) {
      payload = JSON.parse(Buffer.from(line.slice('say-rich '.length), 'base64').toString('utf8'));
    } else if (line.startsWith('edit ')) {
      payload = JSON.parse(Buffer.from(line.split(' ')[2], 'base64').toString('utf8'));
    }
  }
  return { images, models, payload };
};

server.listen(0, '127.0.0.1', async () => {
  const port = server.address().port;
  const refused = async (name, args, message) => {
    connections = [];
    const result = await run(args, port);
    check(name + ': exits 1', result.status === 1);
    check(name + ': says why (' + result.stderr.trim() + ')', result.stderr.includes(message));
    check(name + ': never connects', connections.length === 0);
  };

  connections = [];
  const said = await run(['say', 'Look ![Chart](big.png) and ![again](' + big + ')\n```\n![code](missing.png)\n```', '--image', small, '--image', webp, '--spoken', 'Look'], port);
  check('say succeeds', said.status === 0 && said.stdout.includes('id 7'));
  const sent = decode(connections[0]);
  check('the same file goes once, then the added images', sent.images.length === 3);
  check('the bytes arrive whole', sent.images[0].equals(fs.readFileSync(big)) && sent.images[1].equals(fs.readFileSync(small)) && sent.images[2].equals(fs.readFileSync(webp)));
  check('3 chunks for the big image, 1 each for the small ones', connections[0].lines.filter((line) => line.startsWith('image-chunk ')).length === 5);
  check('the text names attachments, keeps code and appends --image', sent.payload && sent.payload.text
    === 'Look ![Chart](attachment:0) and ![again](attachment:0)\n```\n![code](missing.png)\n```\n\n![](attachment:1)\n![](attachment:2)');
  check('images come before the message line', connections[0].lines.findIndex((line) => line.startsWith('say-rich ')) > connections[0].lines.lastIndexOf('image-end'));
  check('spoken stays', sent.payload && sent.payload.spoken === 'Look');

  connections = [];
  const onlyImage = await run(['say', '--image', small], port);
  check('an image alone is a message', onlyImage.status === 0 && decode(connections[0]).payload.text === '![](attachment:0)');

  connections = [];
  const noImages = await run(['say', 'just **text**'], port);
  check('text without images sends no image lines', noImages.status === 0 && !connections[0].lines.some((line) => line.startsWith('image-')));

  connections = [];
  const example = await run(['say', 'Write `![caption](file)` to send one, or `--image`. Here: ![x](small.jpg)'], port);
  const exampleSent = example.status === 0 ? decode(connections[0]) : null;
  check('an image in inline code stays text, the real one is sent', exampleSent && exampleSent.images.length === 1
    && exampleSent.payload.text === 'Write `![caption](file)` to send one, or `--image`. Here: ![x](attachment:0)');

  connections = [];
  const edited = await run(['edit', '5', 'New ![x](small.jpg)'], port);
  check('edit succeeds', edited.status === 0 && edited.stdout.trim() === 'edited');
  const editSent = decode(connections[0]);
  check('edit sends its image first', editSent.images.length === 1 && editSent.payload.text === 'New ![x](attachment:0)');

  connections = [];
  const set = await run(['say', 'All round:\n' + views(ring.slice(0, 12), 'Robot') + '\nAnd ![one](small.jpg)\n```\n![code](missing.png)\n```'], port);
  const setSent = set.status === 0 ? decode(connections[0]) : null;
  check('a set of 12 views and one image goes out (' + set.stderr.trim() + ')', setSent && setSent.images.length === 13);
  check('views inside the fence are attachments, other fences stay text', setSent && setSent.payload.text.startsWith('All round:\n```views\ntitle: Robot\n![0°](attachment:0)\n![15°](attachment:1)\n')
    && setSent.payload.text.includes('![165°](attachment:11)\n```\nAnd ![one](attachment:12)\n```\n![code](missing.png)\n```'));

  connections = [];
  const full = await run(['say', views(ring.slice(0, 48))], port);
  check('a set takes 48 views', full.status === 0 && decode(connections[0]).images.length === 48);

  connections = [];
  const repeated = await run(['edit', '5', views([ring[0], ring[1], ring[0]])], port);
  const repeatedSent = repeated.status === 0 ? decode(connections[0]) : null;
  check('edit replaces a set, the same file goes once', repeatedSent && repeatedSent.images.length === 2
    && repeatedSent.payload.text === '```views\n![0°](attachment:0)\n![15°](attachment:1)\n![30°](attachment:0)\n```');

  connections = [];
  const big18 = await run(['say', views(sixes.slice(0, 3))], port);
  check('18 MB fits a set', big18.status === 0 && decode(connections[0]).images.length === 3);

  connections = [];
  const model = await run(['say', 'The figure:\n```views\ntitle: Figurine\n![front](' + glb + ')\n```'], port);
  const modelSent = model.status === 0 ? decode(connections[0]) : null;
  check('a 3D file in a views block goes out (' + model.stderr.trim() + ')', modelSent && modelSent.models.length === 1 && modelSent.images.length === 0);
  check('its bytes arrive whole', modelSent && modelSent.models[0].equals(glbBytes));
  check('it is named model:0', modelSent && modelSent.payload.text === 'The figure:\n```views\ntitle: Figurine\n![front](model:0)\n```');
  check('the 3D file comes before the message line', connections[0].lines.findIndex((line) => line.startsWith('say-rich ')) > connections[0].lines.lastIndexOf('model-end'));

  connections = [];
  const withPicture = await run(['say', '```views\n![splat](' + ply + ')\n```\nAnd ![one](small.jpg)'], port);
  const withPictureSent = withPicture.status === 0 ? decode(connections[0]) : null;
  check('a splat PLY and a picture outside the block (' + withPicture.stderr.trim() + ')', withPictureSent && withPictureSent.models.length === 1
    && withPictureSent.images.length === 1 && withPictureSent.payload.text === '```views\n![splat](model:0)\n```\nAnd ![one](attachment:0)');

  connections = [];
  const editedModel = await run(['edit', '5', '```views\n![](' + obj + ')\n```'], port);
  const editedModelSent = editedModel.status === 0 ? decode(connections[0]) : null;
  check('edit carries an OBJ', editedModelSent && editedModelSent.models.length === 1 && editedModelSent.payload.text === '```views\n![](model:0)\n```');

  await refused('a 3D file outside a views block', ['say', '![x](' + glb + ')'], 'a 3D file is shown only inside a ```views block');
  await refused('a 3D file with pictures in one block', ['say', '```views\n![m](' + glb + ')\n![0°](small.jpg)\n```'], 'a ```views block holds either pictures or one 3D file');
  await refused('two 3D files', ['say', '```views\n![a](' + glb + ')\n```\n```views\n![b](' + obj + ')\n```'], 'at most 1 3D file per message, this one has 2');
  await refused('a 3D file too large', ['say', '```views\n![big](' + hugeGlb + ')\n```'], 'huge.glb is 64.0 MB; a 3D file in the chat may be at most 64 MB');
  await refused('a GLB that is no GLB', ['say', '```views\n![x](' + fakeGlb + ')\n```'], 'fake.glb is not a valid GLB file');
  await refused('an OBJ that is no OBJ', ['say', '```views\n![x](' + fakeObj + ')\n```'], 'fake.obj is not a valid OBJ file');
  await refused('a missing 3D file', ['say', '```views\n![x](nothere.glb)\n```'], 'cannot read the 3D file nothere.glb (ENOENT)');
  await refused('plain text cannot carry a 3D file', ['say', '--plain', '```views\n![x](' + glb + ')\n```'], 'images need rich text; leave out --plain');

  await refused('49 views', ['say', views(ring)], 'at most 48 images per message with a set of views, this one has 49');
  await refused('more than 24 MB in a set', ['say', views(sixes.concat([small]))], 'the images are 24.0 MB together, at most 24 MB per message with a set of views');
  await refused('a set does not raise the limit of other fences', ['say', '```views\nno images\n```\n' + five.map((where) => '![](' + where + ')').join(' ')], 'at most 4 images per message, this one has 5');
  await refused('a set checks its files', ['say', views(['nothere.png'])], 'cannot read the image nothere.png (ENOENT)');

  await refused('a missing file', ['say', '![x](nothere.png)'], 'cannot read the image nothere.png (ENOENT)');
  await refused('not an image', ['say', '--image', gif], 'is not a PNG, JPEG or WebP image');
  await refused('one file too large', ['say', '![x](huge.png)'], 'huge.png is larger than 8 MB');
  await refused('too large together', ['say', '![a](half1.png) ![b](half2.png)'], 'the images are 10.0 MB together, at most 8 MB per message');
  await refused('too many images', ['say', five.map((where) => '![](' + where + ')').join(' ')], 'at most 4 images per message, this one has 5');
  await refused('a web address', ['say', '![x](https://example.org/a.png)'], 'only local image files can be shown');
  await refused('plain text cannot carry images', ['say', '--plain', '--image', small], 'images need rich text; leave out --plain');
  await refused('edit checks too', ['edit', '5', '![x](nothere.png)'], 'cannot read the image');

  const help = await run([], port);
  check('help shows --image', help.stderr.includes('[--image PATH]') && help.stderr.includes('at most 4 images and 8 MB per message'));
  check('help shows views', help.stderr.includes('a ```views block holds a set of views') && help.stderr.includes('48 images and 24 MB')
    && help.stderr.includes('a new ```views block replaces the set'));
  check('help shows 3D files', help.stderr.includes('may instead hold one 3D file, ![label](PATH.glb)') && help.stderr.includes('at most 64 MB, 1 per message')
    && help.stderr.includes('images and 3D files as in say'));

  server.close();
  fs.rmSync(dir, { recursive: true, force: true });
  console.log('chat-images-check: ' + (failures === 0 ? 'ok' : failures + ' failures'));
  process.exit(failures === 0 ? 0 : 1);
});
