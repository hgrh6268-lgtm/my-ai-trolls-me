const mineflayer = require('mineflayer');
const bot = mineflayer.createBot({
  host: '127.0.0.1', port: 25566, username: process.argv[2] || 'PermBot',
  version: '1.21.1', auth: 'offline', checkTimeoutInterval: 60000
});
bot.on('spawn', () => {
  console.log('[PermBot] spawn');
  setTimeout(() => { try { bot.chat('/mcai now'); console.log('[PermBot] sent /mcai now'); } catch (e) { console.log('cmd fail ' + e.message); } }, 3000);
});
bot.on('message', (msg) => console.log(`[PermBot] MSG ${msg.toString()}`.slice(0, 400)));
bot.on('kicked', (r) => console.log('[PermBot] kicked ' + JSON.stringify(r).slice(0, 200)));
bot.on('error', (e) => console.log('[PermBot] error ' + e.message));
setTimeout(() => process.exit(0), 14000);
