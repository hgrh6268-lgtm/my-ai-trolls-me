// 真模型实机检阅：三个机器人模拟联机成员，按时间线聊天 / 触发事件，
// 记录界灵每句话，并在最后比对三个客户端各自收到的消息是否一致（联机广播检查）。
// 用法：node tools/bot/live-review.js
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');

const NAMES = ['NanXi', 'LaoWang', 'XiaoYu'];
const t0 = Date.now();
const stamp = () => ((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's';
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const rcon = (...c) => execFileSync('python', [__dirname + '/rcon.py', ...c], { encoding: 'utf8' });

const bots = [];
const seen = {};            // 每个机器人收到的文本集合
const aiLines = [];         // 界灵台词（按时间）
const playerLines = [];     // 玩家台词
let eventStarted = false;
let eventDone = false;
let pleaded = false;

function note(kind, text) {
  const line = `${stamp()} [${kind}] ${text}`;
  console.log(line.slice(0, 400));
  if (kind === 'AI') aiLines.push(text);
}

function say(name, text) {
  const bot = bots.find((b) => b.username === name);
  if (!bot) return;
  bot.chat(text);
  playerLines.push(`${name}：${text}`);
  console.log(`${stamp()} >>> ${name}：${text}`);
}

function create(name) {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name,
    version: '1.21.1', auth: 'offline', checkTimeoutInterval: 180000
  });
  seen[name] = new Set();
  bot.on('error', (e) => console.log(stamp(), `[${name}] error`, e.message));
  bot.on('kicked', (r) => console.log(stamp(), `[${name}] kicked`, r && r.text));
  bot.on('message', (msg) => {
    const text = msg.toString().replace(/\n/g, ' ').trim();
    if (!text) return;
    seen[name].add(text);
    if (name !== NAMES[0]) return;       // 只用第一个机器人打印时间线
    if (text.startsWith('<')) return;    // 玩家自己的话由 say() 打印
    if (text.startsWith('【AI】')) note('AI', text.slice(4));
    else if (/开口时间|求情第|AI裁决|游戏继续|界灵/.test(text)) note('SYS', text);
    else note('MSG', text);
    if (/开口时间|求情第/.test(text) && !pleaded) {
      pleaded = true;
      setTimeout(() => say('NanXi', '别动我啊，我是好意给你看棍子的'), 1200);
      setTimeout(() => say('XiaoYu', '求你放我们一马，我还没去过下界呢'), 2600);
      setTimeout(() => say('LaoWang', '要动就动 XiaoYu，可别动我'), 4000);
    }
    if (text.includes('游戏继续')) eventDone = true;
  });
  bots.push(bot);
  return new Promise((resolve) => bot.once('spawn', resolve));
}

async function press(bot, ms) {
  bot.activateItem();
  const until = Date.now() + ms;
  while (Date.now() < until) { await wait(100); bot.activateItem(); }
  bot.deactivateItem();
}

function stickCount() {
  const out = rcon('/clear NanXi mcai:forget_stick 0');
  const m = out.match(/Found (\d+)/) || out.match(/(?:Found|发现了) (\d+)/);
  if (!m) console.log(stamp(), 'clear 输出：' + out.trim().slice(0, 200));
  return m ? Number(m[1]) : -1;
}

async function waitFor(fn, maxMs) {
  const until = Date.now() + maxMs;
  while (Date.now() < until) { if (fn()) return true; await wait(500); }
  return false;
}

(async () => {
  await Promise.all(NAMES.map(create));
  console.log(stamp(), '全部上线：' + NAMES.join('、'));
  console.log(stamp(), rcon('/difficulty peaceful', '/gamerule doImmediateRespawn true',
    '/effect give NanXi minecraft:resistance 1000000 4 true').trim().split('\n').join(' | '));
  await wait(4000);

  // 1. 成员之间闲聊（与 AI 无关）——界灵应保持沉默
  say('NanXi', '老王你房子盖哪了');
  await wait(1600); say('LaoWang', '就在出生点旁边河边，还没封顶');
  await wait(1600); say('XiaoYu', '那今晚一起下矿不');
  await wait(9000);

  // 2. 直接找界灵说话 + 追问上一句
  say('NanXi', '界灵，你是谁啊');
  await wait(14000);
  say('NanXi', '你刚才那句话是什么意思？');
  await wait(14000);
  say('LaoWang', '界灵，你觉得我们三个谁最菜');
  await wait(14000);

  // 3. 有人死亡
  console.log(stamp(), rcon('/damage LaoWang 40 minecraft:fall').trim());
  await wait(16000);
  say('XiaoYu', '界灵，老王刚才是怎么死的');
  await wait(14000);

  // 4. 有人拿到遗忘木棍
  console.log(stamp(), rcon('/item replace entity NanXi hotbar.0 with mcai:forget_stick 1').trim() || '已给 NanXi 一根遗忘木棍');
  bots[0].setQuickBarSlot(0);
  await wait(1500);
  say('NanXi', '界灵，你看我手里拿的什么');
  await wait(14000);
  console.log(stamp(), '--- /mcai tags ---\n' + rcon('/mcai tags').trim());

  // 5. 触发一轮裁决
  eventStarted = true;
  rcon('/mcai now');
  console.log(stamp(), '--- 已触发 /mcai now ---');
  const ok = await waitFor(() => eventDone, 150000);
  console.log(stamp(), ok ? '--- 裁决结束 ---' : '--- 裁决超时未结束 ---');
  console.log(rcon('/mcai events').trim());
  await wait(6000);

  // 6. 短按：剧痛但记忆还在
  console.log(stamp(), '=== 短按 0.3 秒，木棍数', stickCount());
  await press(bots[0], 300);
  await wait(13000);
  say('XiaoYu', '界灵，老王是怎么死的');
  await wait(14000);

  // 7. 长按：真正抹除
  console.log(stamp(), '=== 长按 6 秒 ===');
  await press(bots[0], 6000);
  await wait(6000);
  console.log(stamp(), '长按后木棍数', stickCount());
  say('XiaoYu', '界灵，老王是怎么死的');
  await wait(14000);
  say('NanXi', '你还记得我们刚才聊了什么吗');
  await wait(14000);
  console.log(stamp(), '--- /mcai memory ---\n' + rcon('/mcai memory').trim());

  // 8. 联机广播一致性
  const base = [...seen[NAMES[0]]].filter((t) => /^【(AI|界灵|AI裁决)/.test(t));
  console.log('\n===== 联机广播比对 =====');
  for (const name of NAMES.slice(1)) {
    const missing = base.filter((t) => !seen[name].has(t));
    console.log(`${name} 收到系统/AI 消息 ${[...seen[name]].filter((t) => /^【(AI|界灵|AI裁决)/.test(t)).length} 条；缺失 ${missing.length} 条`);
    missing.slice(0, 5).forEach((t) => console.log('  缺失：' + t.slice(0, 120)));
  }
  console.log(`NanXi 收到 ${base.length} 条系统/AI 消息`);

  console.log('\n===== 界灵台词汇总（共 ' + aiLines.length + ' 句）=====');
  aiLines.forEach((t, i) => console.log(`${String(i + 1).padStart(2)}. ${t}`));
  console.log('\n===== 玩家发言顺序 =====');
  playerLines.forEach((t) => console.log('  ' + t));
  bots.forEach((b) => b.end('done'));
  setTimeout(() => process.exit(0), 1500);
})().catch((e) => { console.error(stamp(), 'FATAL', e); process.exit(1); });
