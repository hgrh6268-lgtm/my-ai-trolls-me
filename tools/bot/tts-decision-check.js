// 语音开启时的裁决时序检查：记录“放话/裁决/继续”的出现顺序与间隔。
// 两个机器人进服，Alpha 触发一轮裁决，Beta 在开口时间里回一句。
// 用法：node tools/bot/tts-decision-check.js
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const t0 = Date.now();
const stamp = () => ((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's';
const rcon = (...c) => execFileSync('python', [__dirname + '/rcon.py', ...c], { encoding: 'utf8' });
const bots = [];

function create(name, onSpawn) {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name,
    version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('error', (e) => console.log(stamp(), name, 'error', e.message));
  bot.on('message', (m) => {
    const text = m.toString().replace(/\n/g, ' ').trim();
    if (name !== 'Alpha') return;
    if (/^【AI】|^【AI裁决】|开口时间|游戏继续|世界冻结/.test(text)) {
      console.log(stamp(), text.slice(0, 220));
    }
    if (text.includes('开口时间')) {
      setTimeout(() => { bots[1].chat('界灵，放过我吧，我下次给你带钻石'); }, 1500);
    }
  });
  bot.once('spawn', onSpawn);
  bots.push(bot);
}

create('Alpha', () => setTimeout(() => { rcon('/mcai now'); console.log(stamp(), '>>> /mcai now'); }, 3000));
create('Beta', () => {});
setTimeout(() => process.exit(0), 110000);
