import { useState } from 'react';
import * as Clipboard from 'expo-clipboard';
import { Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { palette } from '../theme/demoTheme';
import { rawJson } from '../utils/demoUtils';

export function RawResponsePanel({
  method,
  value,
  error,
  loading,
  emptyMessage,
  request,
  resolved = false,
  defaultExpanded = false,
}) {
  const [expanded, setExpanded] = useState(defaultExpanded);
  const [copied, setCopied] = useState(false);
  const payload = error ? { error } : value;
  const hasResponse = Boolean(error) || resolved || (value !== null && value !== undefined);

  const copyResponse = async () => {
    await Clipboard.setStringAsync(rawJson(payload));
    setCopied(true);
    setTimeout(() => setCopied(false), 1400);
  };

  return (
    <View style={styles.panel}>
      <View style={styles.heading}>
        <View style={styles.identity}>
          <Text style={styles.method}>{method}</Text>
          <Text style={styles.caption}>
            {loading
              ? 'Requesting…'
              : error?.startsWith('SDK not called:')
                ? 'Local validation error'
                : hasResponse
                  ? 'Exact SDK response'
                  : 'No response yet'}
          </Text>
        </View>
        <View style={styles.actions}>
          {hasResponse ? (
            <Pressable accessibilityRole="button" hitSlop={8} onPress={copyResponse}>
              <Text style={styles.toggle}>{copied ? 'Copied' : 'Copy'}</Text>
            </Pressable>
          ) : null}
          <Pressable
            accessibilityRole="button"
            accessibilityState={{ expanded }}
            hitSlop={8}
            onPress={() => setExpanded((current) => !current)}
          >
            <Text style={styles.toggle}>{expanded ? 'Hide raw' : 'Show raw'}</Text>
          </Pressable>
        </View>
      </View>
      {expanded ? (
        <>
          {request !== undefined ? (
            <>
              <Text style={styles.responseLabel}>Submitted input</Text>
              <Text selectable style={[styles.code, styles.codeAfterLabel]}>
                {rawJson(request)}
              </Text>
            </>
          ) : null}
          {hasResponse ? (
            <>
              {request !== undefined ? <Text style={styles.responseLabel}>Output</Text> : null}
              <Text selectable style={[styles.code, request !== undefined && styles.codeAfterLabel]}>
                {rawJson(payload)}
              </Text>
            </>
          ) : (
            <Text style={styles.empty}>{emptyMessage}</Text>
          )}
        </>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: { marginTop: 16, paddingTop: 16, borderTopWidth: 1, borderTopColor: palette.line },
  heading: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  identity: { flex: 1, paddingRight: 14 },
  actions: { flexDirection: 'row', alignItems: 'center', gap: 14 },
  method: {
    color: palette.ink,
    fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }),
    fontSize: 12,
    fontWeight: '700',
  },
  caption: { marginTop: 3, color: palette.muted, fontSize: 11 },
  toggle: { color: palette.blue, fontSize: 12, fontWeight: '700' },
  responseLabel: { marginTop: 12, color: palette.muted, fontSize: 11, fontWeight: '700' },
  code: {
    marginTop: 12,
    padding: 12,
    borderRadius: 9,
    overflow: 'hidden',
    backgroundColor: palette.navy,
    color: '#DDE6FF',
    fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }),
    fontSize: 11,
    lineHeight: 17,
  },
  codeAfterLabel: { marginTop: 6 },
  empty: { marginTop: 12, color: palette.muted, fontSize: 12, lineHeight: 18 },
});
