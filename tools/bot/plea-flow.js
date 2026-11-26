// 流程测试：两个机器人进服，Alpha 用 /mcai now 触发裁决，
// 每轮求情开始后各说一句话，记录完整聊天时间线。
// 用法：node tools/bot/plea-flow.js [运行秒数=170]
const mineflayer = require('mineflayer');
const DURATION_MS = (Number(process.argv[2]) || 170) * 1000;
const t0 = Date.now();
const stamp = () => ((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's';
const spokenBy = {};   // 每个机器人各自记住已经说过话的轮次
const REPEATS = Number(process.argv[3]) || 0;   // 首轮结束后再自动触发几次
let repeatsLeft = REPEATS;

function log(name, msg) {
  console.log(`${stamp()} [${name}] ${msg}`.slice(0, 230));
}

function create(name, onSpawn) {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name,
    version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('spawn', () => { log(name, 'spawn'); onSpawn(bot); });
  bot.on('error', (e) => log(name, 'error ' + e.message));
  bot.on('kicked', (r) => log(name, 'kicked ' + (r && r.text ? r.text : '')));
  bot.on('packet', (data, meta) => {
    if (meta.name === 'player_chat' || meta.name === 'system_chat') {
      log(name, 'RAW ' + meta.name + ' ' + JSON.stringify(data).slice(0, 260));
    }
  });
  bot.on('message', (msg) => {
    const text = msg.toString();
    if (msg.type !== 'system') log(name, 'TYPE ' + msg.type + ' ' + text.slice(0, 120));
    log(name, 'MSG ' + text);
    const round = text.match(/(求情第 (\d)\/\d 轮|开口时间)/);
    // 只有 1 轮时系统提示写“开口时间”，统一折算成第 1 轮
    if (name === 'BotAlpha' && text.includes('游戏继续')) {
      Object.values(spokenBy).forEach((set) => set.clear());
      if (repeatsLeft > 0) {
        repeatsLeft -= 1;
        setTimeout(() => { bot.chat('/mcai now'); log(name, '--- 再次触发 /mcai now ---'); }, 8000);
      }
    }
    spokenBy[name] = spokenBy[name] || new Set();
    const roundNo = round ? (round[2] || '1') : null;
    if (round && !spokenBy[name].has(roundNo)) {
      spokenBy[name].add(roundNo);
      const lines = {
        1: ['BotAlpha：求你了，别对我用那张牌，我把钻石都给你。', 'BotBeta：Alpha 是新来的，冲我去。'],
        2: ['BotAlpha：你要是放过 Beta，我以后天天给你上供。', 'BotBeta：打我你也拿不到好处，不如放了我们。'],
        3: ['BotAlpha：最后一句话：规矩高于情绪，你说过不恶意攻击。', 'BotBeta：对，规则高于情绪。'],
      }[roundNo] || [];
      lines.forEach((line, i) => setTimeout(() => {
        if (line.startsWith(name + '：')) {
          const say = line.split('：').slice(1).join('：');
          bot.chat(say);
          log(name, 'SENT ' + say);
        }
      }, 1500 + i * 600));
    }
  });
  bots.push(bot);
  return bot;
}

const bots = [];
create('BotAlpha', (bot) => {
  setTimeout(() => { bot.chat('/mcai now'); log('BotAlpha', 'sent /mcai now'); }, 3000);
});
create('BotBeta', () => {});
// 设了 NOW_AT（秒）就在那一刻再发一次 /mcai now，用来验证“一轮进行中”的提示
const NOW_AT = Number(process.env.NOW_AT || 0);
if (NOW_AT > 0) {
  setTimeout(() => { bots[0].chat('/mcai now'); log('BotAlpha', '>>> 会话进行中再发 /mcai now'); }, NOW_AT * 1000);
}
setTimeout(() => process.exit(0), DURATION_MS);
