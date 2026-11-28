// 冻结实测用：连上 dev 服务器、站着不动、把收到的系统消息打出来
const mineflayer = require('mineflayer');
const bot = mineflayer.createBot({host:'127.0.0.1', port:25566, username:'BotAlpha',
  version:'1.21.1', auth:'offline', checkTimeoutInterval:60000});
bot.on('spawn', () => console.log('spawn', bot.entity.position.toString()));
bot.on('message', m => console.log('MSG', m.toString().slice(0, 200)));
bot.on('error', e => console.log('err', e.message));
bot.on('end', r => console.log('end', r));
setTimeout(() => process.exit(0), 600000);
