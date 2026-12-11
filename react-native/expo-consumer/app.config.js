// Juspay's build step downloads its assets by client id, and the id isn't kept in this repo.
// Set JUSPAY_CLIENT_ID in the shell that runs `expo prebuild`, to an id registered with Juspay:
//
//   JUSPAY_CLIENT_ID=<your-client-id> npx expo prebuild
//
// With an id, Juspay is built in. With none, it's left out of the gateways and the console
// shows it as unavailable. Run prebuild again after changing it.
const PAYMENT_PLUGIN = '@lokal-dev/react-native-payment';
const JUSPAY = 'juspay';

module.exports = ({ config }) => {
  const clientId = (process.env.JUSPAY_CLIENT_ID ?? '').trim();
  return {
    ...config,
    plugins: config.plugins.map((plugin) => {
      if (!Array.isArray(plugin) || plugin[0] !== PAYMENT_PLUGIN) return plugin;
      const [name, props] = plugin;
      return [
        name,
        clientId
          ? { ...props, juspay: { clientId } }
          : { ...props, gateways: props.gateways.filter((gateway) => gateway !== JUSPAY) },
      ];
    }),
  };
};
