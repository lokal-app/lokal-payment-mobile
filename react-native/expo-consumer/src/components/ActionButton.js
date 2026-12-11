import { Pressable, StyleSheet, Text } from 'react-native';
import { palette } from '../theme/demoTheme';

export function ActionButton({ children, disabled, inline = false, onPress, secondary = false }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [
        styles.button,
        secondary && styles.secondary,
        inline && styles.inline,
        disabled && styles.disabled,
        pressed && !disabled && styles.pressed,
      ]}
    >
      <Text style={[
        styles.label,
        secondary && styles.secondaryLabel,
        disabled && styles.disabledLabel,
      ]}>
        {children}
      </Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  button: {
    minHeight: 44,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: 12,
    paddingHorizontal: 16,
    paddingVertical: 11,
    borderRadius: 11,
    backgroundColor: palette.blue,
  },
  secondary: {
    marginTop: 0,
    borderWidth: 1,
    borderColor: '#B9C7EA',
    backgroundColor: palette.blueSoft,
  },
  inline: { flex: 1, marginTop: 0 },
  pressed: { opacity: 0.78, transform: [{ scale: 0.995 }] },
  disabled: { borderColor: '#E3E7ED', backgroundColor: '#EEF1F5' },
  label: { color: palette.white, fontSize: 14, fontWeight: '700' },
  secondaryLabel: { color: '#274786' },
  disabledLabel: { color: '#98A2B3' },
});
