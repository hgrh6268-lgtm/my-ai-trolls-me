// 两个模拟“已装模组”的客户端：登录后向服务端声明 mcai 的自定义通道，
// 然后记录收到的 reveal / tts_audio 包，用来验证多人时是否都收到。
const mineflayer = require('mineflayer');
const CHANNELS = ['mcai:reveal', 'mcai:tts_audio', 'mcai:ai_status', 'mcai:config_sync'];

function stamp() {
  return new Date().toISOString().slice(11, 23);
}

const bots = ['BotAlpha', 'BotBeta'].map((name) => {
  const bot = mineflayer.createBot({
    host: '127.0.0.1', port: 25566, username: name,
    version: '1.21.1', auth: 'offline', checkTimeoutInterval: 120000
  });
  bot.on('spawn', () => {
    console.log(`${stamp()} [${name}] spawn`);
    const data = Buffer.from(CHANNELS.join('\u0000') + '\u0000', 'utf8');
    bot._client.write('custom_payload', { channel: 'minecraft:register', data });
    console.log(`${stamp()} [${name}] registered ${CHANNELS.length} channels`);
  });
  bot.on('error', (e) => console.log(`${stamp()} [${name}] error ${e.message}`));
  bot.on('kicked', (r) => console.log(`${stamp()} [${name}] kicked`));
  bot.on('message', (msg) => {
    const text = msg.toString();
    console.log(`${stamp()} [${name}] MSG ${text}`.slice(0, 220));
  });
  bot.on('packet', (data, meta) => {
    if (meta.name === 'custom_payload') {
      const ch = data.channel;
      if (ch && ch.startsWith('mcai:')) {
        const size = data.data ? data.data.length : 0;
        console.log(`${stamp()} [${name}] PACKET ${ch} ${size}B`);
      }
    }
  });
  return bot;
});

setTimeout(() => { process.exit(0); }, 120000);
