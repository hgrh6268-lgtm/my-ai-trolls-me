// 验证「裁决进行到一半才开隐身」时，AI 眼里的名单是否干净
//   两人在线 → 触发一轮（都可见）→ 读取中时 A 开隐身 → 求情后重新裁决
// 期望：那次 prompt 里只有一个 P 编号（Witness）+ 一行 ???，不再有 P=StealthTester
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');

const A = 'StealthTester';
const B = 'Witness';
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const rcon = (...cmds) => execFileSync('python', [__dirname + '/rcon.py', ...cmds],
  { encoding: 'utf-8', env: { ...process.env, MSYS_NO_PATHCONV: '1' } });

function mk(name) {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name, version: '1.21.1',
    auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('message', (m) => { const t = m.toString(); if (t.trim()) log(`[${name}] ${t}`); });
  bot.on('error', (e) => log(`[${name}] err`, e.message));
  bot._client.on('action_bar', (p) => {
    try { log(`[${name}] BAR ${p.text.value.text.value}`); } catch (e) { /* ignore */ }
  });
  return bot;
}
const spawned = (bot) => new Promise((r) => { if (bot.entity) return r(); bot.once('spawn', r); });

async function press(bot, item, holdMs, label) {
  log(label, '→', item);
  rcon(`/item replace entity ${A} hotbar.0 with ${item} 1`);
  await wait(1500);
  bot.setQuickBarSlot(0);
  await wait(1500);
  bot.activateItem();
  await wait(holdMs);
  bot.deactivateItem();
  await wait(1500);
}

(async () => {
  const botA = mk(A);
  const botB = mk(B);
  await Promise.all([spawned(botA), spawned(botB)]);
  rcon('/gamerule doMobSpawning false', '/time set day',
       `/effect give ${A} minecraft:resistance 9999 4`,
       `/effect give ${B} minecraft:resistance 9999 4`,
       `/tp ${A} 0 100 0`, `/tp ${B} 3 100 0`,
       '/fill -8 99 -8 8 99 8 minecraft:stone', '/fill -8 100 -8 8 106 8 minecraft:air');
  await wait(1500);

  log('触发一轮（此时两人都可见）');
  await press(botA, 'mcai:refresh_stick', 250, '轻点刷新木棍');
  await wait(6000);

  log('裁决进行中，让 A 开隐身');
  await press(botA, 'mcai:stealth_stick', 5400, '长按隐身木棍');
  await wait(70000);

  log('done');
  setTimeout(() => process.exit(0), 300);
})();
