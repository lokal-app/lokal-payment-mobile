import { useState } from 'react';
import { Platform, StyleSheet, Text, View } from 'react-native';
import { ActionButton } from './ActionButton';
import { palette } from '../theme/demoTheme';
import { bridgeStatus, describeError, parseJsonObject, paymentOrderPreview } from '../utils/demoUtils';

export function GatewayRail({
  gateway,
  report,
  listenerReady,
  modified,
  onEdit,
  onStart,
  orderInput,
  paymentInFlight,
}) {
  const status = bridgeStatus(report, gateway.code);
  const disabled = !listenerReady || status.tone !== 'ready' || paymentInFlight;
  const [orderValidationError, setOrderValidationError] = useState(null);

  const start = () => {
    try {
      const order = parseJsonObject(orderInput, 'The payment order');
      setOrderValidationError(null);
      onStart(gateway, order);
    } catch (error) {
      setOrderValidationError(`SDK not called: ${describeError(error)}`);
    }
  };

  return (
    <View style={styles.rail}>
      <View style={styles.heading}>
        <View style={styles.mark}><Text style={styles.markText}>{gateway.mark}</Text></View>
        <View style={styles.identity}>
          <Text style={styles.name}>{gateway.name}</Text>
          <Text style={styles.mode}>{gateway.mode}</Text>
        </View>
        <View style={[
          styles.statusChip,
          status.tone === 'ready' && styles.statusChipReady,
          status.tone === 'unavailable' && styles.statusChipUnavailable,
        ]}>
          <Text style={[
            styles.statusChipText,
            status.tone === 'ready' && styles.statusChipTextReady,
            status.tone === 'unavailable' && styles.statusChipTextUnavailable,
          ]}>
            {status.label}
          </Text>
        </View>
      </View>
      <Text style={styles.description}>{gateway.description}</Text>
      <Text style={styles.detail}>{status.detail}</Text>
      {gateway.warning ? <Text style={styles.warning}>{gateway.warning}</Text> : null}
      <View style={styles.inputSummary}>
        <Text style={styles.inputLabel}>Payment input</Text>
        <Text numberOfLines={1} style={styles.inputValue}>
          {modified ? 'Modified' : 'Default'} · {paymentOrderPreview(orderInput)}
        </Text>
      </View>
      {orderValidationError ? <Text style={styles.error}>{orderValidationError}</Text> : null}
      <View style={styles.actionRow}>
        <ActionButton inline secondary onPress={onEdit}>Edit data</ActionButton>
        <ActionButton inline disabled={disabled} onPress={start}>{gateway.action}</ActionButton>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  rail: { paddingVertical: 18, borderTopWidth: 1, borderTopColor: palette.line },
  heading: { flexDirection: 'row', alignItems: 'center' },
  mark: { width: 38, height: 38, alignItems: 'center', justifyContent: 'center', borderRadius: 10, backgroundColor: palette.navy },
  markText: { color: palette.white, fontSize: 12, fontWeight: '800' },
  identity: { flex: 1, marginLeft: 11 },
  name: { color: palette.ink, fontSize: 16, fontWeight: '700' },
  mode: { marginTop: 2, color: palette.muted, fontSize: 11 },
  statusChip: { paddingHorizontal: 9, paddingVertical: 5, borderRadius: 99, backgroundColor: '#EEF1F5' },
  statusChipReady: { backgroundColor: palette.greenSoft },
  statusChipUnavailable: { backgroundColor: palette.redSoft },
  statusChipText: { color: palette.muted, fontSize: 11, fontWeight: '700' },
  statusChipTextReady: { color: palette.green },
  statusChipTextUnavailable: { color: palette.red },
  description: { marginTop: 12, color: '#344054', fontSize: 13, lineHeight: 19 },
  detail: { marginTop: 6, color: palette.muted, fontSize: 11, lineHeight: 16 },
  warning: { marginTop: 8, color: palette.red, fontSize: 11, lineHeight: 16, fontWeight: '600' },
  inputSummary: { marginTop: 12, padding: 11, borderRadius: 10, backgroundColor: '#F1F4F9' },
  inputLabel: { color: palette.muted, fontSize: 10, fontWeight: '700', textTransform: 'uppercase', letterSpacing: 0.35 },
  inputValue: {
    marginTop: 4,
    color: palette.ink,
    fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }),
    fontSize: 11,
  },
  error: { marginTop: 12, color: palette.red, fontSize: 12, lineHeight: 18, fontWeight: '600' },
  actionRow: { flexDirection: 'row', gap: 10, marginTop: 12 },
});
