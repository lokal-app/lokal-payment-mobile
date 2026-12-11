const { getDefaultConfig } = require('expo/metro-config');

// Expo detects the npm workspaces in the root package.json automatically.
module.exports = getDefaultConfig(__dirname);
