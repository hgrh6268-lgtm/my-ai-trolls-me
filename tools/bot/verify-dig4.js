const mineflayer = require('mineflayer');
const { execFileSync } = require('child_process');
const rcon = (c) => { try { return execFileSync('python', [__dirname + '/rcon.py', c], { encoding: 'utf8' }).replace(/>>>[^\n]*\n/, '').trim(); } catch (e) { return 'ERR'; } };
const wait = ms => new Promise(r => setTimeout(r, ms));
const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25566, username: 'DigBot', version: '1.21.1', auth: 'offline', checkTimeoutInterval: 60000 });
bot.on('error', e => console.log('ERR', e.message));
bot.once('spawn', async () => {
  // 生存模式（不设 peaceful），挖 bot 附近天然方块
  rcon('/gamemode survival DigBot'); await wait(500);
  const p = bot.entity.position;
  const P = new (require('vec3'))(Math.floor(p.x), Math.floor(p.y) - 1, Math.floor(p.z));
  const target = bot.blockAt(P);
  console.log('脚下方块=' + (target ? target.name : 'null') + ' 位置=' + P.toString());
  if (target && target.name !== 'air') {
    try { await bot.dig(target); console.log('dig ok'); } catch (e) { console.log('dig err ' + e.message); }
    await wait(1000);
    console.log('挖后=' + (bot.blockAt(P) ? bot.blockAt(P).name : 'air'));
  }
  await wait(1500);
  bot.end('done'); setTimeout(() => process.exit(0), 800);
});
