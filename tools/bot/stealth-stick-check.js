// 隐身木棍回归：长按右键 5 秒开 / 再长按 5 秒关，看 actionbar 提示
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');

const NAME = 'StickTester';
const bot = mineflayer.createBot({
  host: '127.0.0.1', port: 25566, username: NAME,
  version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
});
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const rcon = (...cmds) => execFileSync('python', [__dirname + '/rcon.py', ...cmds],
  { encoding: 'utf-8', env: { ...process.env, MSYS_NO_PATHCONV: '1' } });

let bar = [];
bot._client.on('action_bar', (p) => {
  try {
    const text = p.text.value.text.value;
    bar.push(text);
    log('BAR', text);
  } catch (e) {
    log('BAR?', JSON.stringify(p).slice(0, 120));
  }
});

bot.on('error', (e) => log('err', e.message));
bot.on('end', (r) => log('end', r));

async function hold(label, ms) {
  log(label, '按下');
  bot.activateItem();
  await wait(ms);
  bot.deactivateItem();
  await wait(800);
}

bot.once('spawn', async () => {
  log('spawn', bot.entity.position.toString());
  await wait(1000);
  rcon(`/gamemode survival ${NAME}`, `/tp ${NAME} 0 100 0`,
       `/item replace entity ${NAME} hotbar.0 with mcai:stealth_stick 1`);
  await wait(600);
  bot.setQuickBarSlot(0);
  await wait(600);

  await hold('第一次长按', 5300);
  await hold('第二次长按', 5300);

  log('actionbar 收集数', bar.length);
  log(bar.some((s) => s.includes('隐身已开启')) ? 'PASS 开启提示' : 'FAIL 没看到开启提示');
  log(bar.some((s) => s.includes('隐身已关闭')) ? 'PASS 关闭提示' : 'FAIL 没看到关闭提示');
  log(bar.some((s) => s.includes('隐身切换中')) ? 'PASS 蓄力进度提示' : 'WARN 没抓到进度提示（可能太快）');
  setTimeout(() => process.exit(0), 500);
});
