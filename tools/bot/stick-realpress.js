// 更贴近真人：按住右键期间每 100ms 重发一次 use_item 包（真人客户端会持续发包），
// 验证 ForgetRitual 的服务端 tick 计时不会被重复 begin() 重置。
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const bot = mineflayer.createBot({
  host: '127.0.0.1', port: 25566, username: 'PressTester',
  version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
});
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const rcon = (...c) => execFileSync('python', [__dirname + '/rcon.py', ...c], { encoding: 'utf-8' });
const count = () => {
  const out = rcon('/clear PressTester mcai:forget_stick 0');
  const m = out.match(/Found (\d+)/);
  return m ? Number(m[1]) : -1;
};

bot.on('message', (m) => {
  const t = m.toString();
  if (t.includes('遗忘木棍') || t.includes('记忆') || t.includes('AI')) log('MSG', t.slice(0, 170));
});
bot.on('error', (e) => log('error', e.message));

bot.once('spawn', async () => {
  await wait(700);
  log(rcon('/gamerule doMobSpawning false',
    '/effect give PressTester minecraft:regeneration 200 10',
    '/effect give PressTester minecraft:resistance 200 4',
    '/item replace entity PressTester hotbar.0 with mcai:forget_stick 1').trim());
  bot.setQuickBarSlot(0);
  await wait(500);
  log('起始木棍数', count());

  // 阶段1：短按（按下后 300ms 松开），期间重发 3 次
  log('=== 短按 0.3 秒 ===');
  bot.activateItem();
  for (let i = 0; i < 3; i++) { await wait(100); bot.activateItem(); }
  await wait(200);
  bot.deactivateItem();
  await wait(800);
  log('短按后木棍数', count());

  // 阶段2：按住 6 秒，期间持续重发（真人按住的行为）
  log('=== 持续按住 6 秒（每 100ms 重发）===');
  bot.activateItem();
  const until = Date.now() + 6000;
  while (Date.now() < until) {
    await wait(100);
    bot.activateItem();
  }
  bot.deactivateItem();
  await wait(1000);
  log('长按后木棍数', count());

  setTimeout(() => process.exit(0), 1500);
});
setTimeout(() => process.exit(0), 60000);
