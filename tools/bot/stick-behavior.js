// 让两个机器人各自拿一根木棍，连跑 3 轮裁决，
// 观察真模型面对持棍者时选善意/恶意牌的倾向和语气。
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const rcon = (...c) => execFileSync('python', [__dirname + '/rcon.py', ...c], { encoding: 'utf-8' });
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);

const bots = ['StickA', 'StickB'].map((name) => {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name,
    version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('message', (m) => {
    const t = m.toString();
    if (t.startsWith('【AI裁决】') || t.startsWith('【AI】')) log(name, t.slice(0, 180));
  });
  bot.on('error', (e) => log(name, 'error', e.message));
  return bot;
});

let started = false;
bots[0].on('spawn', () => {
  setTimeout(() => {
    log(rcon('/op StickA', '/op StickB', '/gamerule doMobSpawning false',
      '/effect give StickA minecraft:regeneration 200 10',
      '/effect give StickA minecraft:resistance 200 4',
      '/effect give StickB minecraft:regeneration 200 10',
      '/effect give StickB minecraft:resistance 200 4',
      '/item replace entity StickA hotbar.0 with mcai:forget_stick 1',
      '/item replace entity StickB hotbar.0 with mcai:forget_stick 1').trim());
    bots[0].chat('/mcai now');
    started = true;
    log('两人各持一根木棍，已触发裁决');
  }, 2000);
});

// 每轮结束后再触发一次
let done = 0;
bots[0].on('message', (m) => {
  if (!started || done >= 2) return;
  if (m.toString().includes('裁决完成')) {
    done++;
    log('第 ' + (done + 1) + ' 轮准备触发');
    setTimeout(() => bots[0].chat('/mcai now'), 8000);
  }
});
setTimeout(() => process.exit(0), 250000);
