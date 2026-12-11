import { StatusBar, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { palette } from '../theme/demoTheme';

export function useScreenInsets() {
  return useSafeAreaInsets();
}

export function ScreenStatusBar() {
  const insets = useSafeAreaInsets();

  return (
    <>
      <StatusBar barStyle="light-content" backgroundColor={palette.navy} />
      <View
        pointerEvents="none"
        style={[styles.background, { height: insets.top }]}
      />
    </>
  );
}

const styles = StyleSheet.create({
  background: {
    position: 'absolute',
    zIndex: 20,
    top: 0,
    right: 0,
    left: 0,
    backgroundColor: palette.navy,
  },
});
