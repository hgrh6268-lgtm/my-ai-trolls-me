const mineflayer = require('mineflayer');
const bot = mineflayer.createBot({host:'127.0.0.1', port:25566, username:'TestDummy',
  version:'1.21.1', auth:'offline', checkTimeoutInterval:60000});
bot.on('spawn', () => console.log('spawn', bot.entity.position.toString()));
bot.on('message', m => console.log('MSG', m.toString().slice(0,160)));
bot.on('error', e => console.log('err', e.message));
setTimeout(() => process.exit(0), 150000);
