// 遗忘木棍交互测试：轻点威慑 / 中途松手 / 按住满 5 秒抹除
// 用法：开发服起来后 node tools/bot/stick-hold.js
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const bot = mineflayer.createBot({
  host: '127.0.0.1', port: 25566, username: 'HoldTester',
  version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
});
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
// 用只读的 /clear ... 0 查询数量，绕开 mineflayer 的背包解析问题
const rcon = (...cmds) => execFileSync('python', [__dirname + '/rcon.py', ...cmds], { encoding: 'utf-8' });
const count = () => {
  const out = rcon('/clear HoldTester mcai:forget_stick 0');
  const m = out.match(/Found (\d+)/);
  return m ? Number(m[1]) : out.trim().slice(0, 80);
};

async function hold(label, ms) {
  log(label, '按下右键，木棍数 =', count());
  bot.activateItem();
  await wait(ms);
  bot.deactivateItem();
  await wait(900);
  log(label, '松开右键，木棍数 =', count());
}

bot.on('message', (m) => {
  const text = m.toString();
  if (text.includes('AI') || text.includes('记') || text.includes('仪式') || text.includes('痛')) {
    log('MSG', text.slice(0, 180));
  }
});
bot.on('error', (e) => log('error', e.message));

bot.once('spawn', async () => {
  log('spawn');
  await wait(800);
  try {
    console.log(rcon('/gamerule doMobSpawning false',
      '/effect give HoldTester minecraft:regeneration 200 10',
      '/effect give HoldTester minecraft:resistance 200 4',
      '/item replace entity HoldTester hotbar.0 with mcai:forget_stick 1').trim());
  } catch (e) {
    log('give 失败', e.message);
    return;
  }
  await wait(1000);
  bot.setQuickBarSlot(0);
  log('选中快捷栏第 1 格，木棍数 =', count());

  await hold('【1 轻点 1.2 秒】', 1200);
  await hold('【2 按住 3.5 秒】', 3500);
  await hold('【3 按住 6.2 秒】', 6200);
  log('测试完成，最终木棍数 =', count());
  setTimeout(() => process.exit(0), 1500);
});
setTimeout(() => process.exit(0), 60000);
