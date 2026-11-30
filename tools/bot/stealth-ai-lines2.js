// 隐身木棍 × AI 台词真实测试 v2
//   A = StealthTester（会开隐身），B = Witness（对照）
// 每轮先等 AI 回到"正常"（空闲），再用刷新木棍触发，避免"已有一轮裁决正在进行"。
// 隐身轮里 A 说一句特征口令、B 说一句对照口令，用来验证聊天入库是否被切断。
// 用法：开发服起来后 node tools/bot/stealth-ai-lines2.js
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const HOST = '127.0.0.1';
const PORT = 25566;
const A = 'StealthTester';
const B = 'Witness';
const LOG = path.join(process.env.TEMP || __dirname, 'ai-lines2.log');
fs.writeFileSync(LOG, '');

const t0 = Date.now();
function log(...parts) {
  const line = ((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's ' + parts.join(' ');
  console.log(line);
  fs.appendFileSync(LOG, line + '\n');
}
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const rcon = (...cmds) => execFileSync('python', [__dirname + '/rcon.py', ...cmds],
  { encoding: 'utf-8', env: { ...process.env, MSYS_NO_PATHCONV: '1' } });
const rconOut = (cmd) => rcon(cmd).split('\n').filter((l) => !l.startsWith('>>>')).join('\n').trim();

function mk(name) {
  const bot = mineflayer.createBot({
    host: HOST, port: PORT, username: name, version: '1.21.1',
    auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('message', (m) => {
    const text = m.toString();
    if (text.trim()) log(`[${name}] ${text}`);
  });
  bot.on('error', (e) => log(`[${name}] err ${e.message}`));
  bot.on('end', (r) => log(`[${name}] end ${r}`));
  return bot;
}

const spawned = (bot) => new Promise((resolve) => {
  if (bot.entity) return resolve();
  bot.once('spawn', resolve);
});

async function waitIdle(budgetMs = 120000) {
  const start = Date.now();
  while (Date.now() - start < budgetMs) {
    const status = rconOut('/mcai status');
    if (status.includes('正常')) return true;
    log('  等空闲…', status.slice(0, 60));
    await wait(4000);
  }
  return false;
}

async function useItem(bot, item, holdMs) {
  rcon(`/item replace entity ${A} hotbar.0 with ${item} 1`);
  await wait(600);
  bot.setQuickBarSlot(0);
  await wait(400);
  bot.activateItem();
  await wait(holdMs);
  bot.deactivateItem();
  await wait(1500);
}

async function round(label, botA, botB, opts = {}) {
  log(`=== 轮次：${label} ===`);
  const idle = await waitIdle();
  log('  空闲检查', idle ? 'OK' : '超时');
  await useItem(botA, 'mcai:refresh_stick', 250);
  await wait(2500);
  log('  状态 →', rconOut('/mcai status').slice(0, 80));
  if (opts.sayA) { botA.chat(opts.sayA); log(`  A 说话：${opts.sayA}`); }
  if (opts.sayB) { botB.chat(opts.sayB); log(`  B 说话：${opts.sayB}`); }
  await wait(48000);
}

(async () => {
  const botA = mk(A);
  const botB = mk(B);
  await Promise.all([spawned(botA), spawned(botB)]);
  log('两个玩家都已上线');

  rcon('/gamerule doMobSpawning false', '/time set day', '/difficulty normal',
       '/kill @e[type=zombie]', '/kill @e[type=wolf]',
       '/effect give ' + A + ' minecraft:resistance 9999 4',
       '/effect give ' + B + ' minecraft:resistance 9999 4',
       `/tp ${A} 0 100 0`, `/tp ${B} 3 100 0`,
       '/fill -8 99 -8 8 99 8 minecraft:stone', '/fill -8 100 -8 8 106 8 minecraft:air');
  await wait(1500);

  await round('基线：两人都可见', botA, botB,
    { sayA: '基线口令-甲', sayB: '基线口令-乙' });

  await useItem(botA, 'mcai:stealth_stick', 5400);
  await round('A 已隐身（第 1 次）', botA, botB,
    { sayA: '隐形口令X9', sayB: '公开口令Y7' });

  await round('A 已隐身（第 2 次）', botA, botB,
    { sayA: '隐形口令Z3', sayB: '公开口令W5' });

  await useItem(botA, 'mcai:stealth_stick', 5400);
  await round('A 已显形', botA, botB,
    { sayA: '显形口令-甲', sayB: '显形口令-乙' });

  log('全部完成，日志：' + LOG);
  setTimeout(() => process.exit(0), 500);
})();
