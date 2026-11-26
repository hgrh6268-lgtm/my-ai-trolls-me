// 持棍者保护测试：给 BotAlpha 一根木棍，触发一轮裁决；
// 假模型故意挑恶意牌打它，服务端应硬拦截并说“不行……”。
const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const bot = mineflayer.createBot({
  host: '127.0.0.1', port: 25566, username: 'BotAlpha',
  version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
});
const t0 = Date.now();
const log = (...a) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's', ...a);
const rcon = (...cmds) => execFileSync('python', [__dirname + '/rcon.py', ...cmds], { encoding: 'utf-8' });

bot.on('message', (m) => {
  const text = m.toString();
  if (text.startsWith('【') || text.includes('禁忌') || text.includes('不行')) {
    log('MSG', text.slice(0, 190));
  }
});
bot.on('error', (e) => log('error', e.message));
bot.once('spawn', () => {
  setTimeout(() => {
    log(rcon('/gamerule doMobSpawning false',
      '/effect give BotAlpha minecraft:regeneration 200 10',
      '/effect give BotAlpha minecraft:resistance 200 4',
      '/item replace entity BotAlpha hotbar.0 with mcai:forget_stick 1',
      '/mcai tags').trim());
    bot.chat('/mcai now');
    log('已触发 /mcai now');
  }, 1500);
});
setTimeout(() => process.exit(0), 95000);
