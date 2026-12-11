import { useEffect, useState } from 'react';
import { usePreventRemove } from '@react-navigation/native';
import * as Clipboard from 'expo-clipboard';
import {
  Keyboard,
  KeyboardAvoidingView,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { ScreenStatusBar, useScreenInsets } from '../components/ScreenStatusBar';

const colors = {
  ink: '#111827',
  muted: '#667085',
  paper: '#F5F7FA',
  white: '#FFFFFF',
  line: '#D8DEE8',
  navy: '#101C3A',
  blue: '#2854C5',
  blueSoft: '#E9EFFF',
  green: '#147A55',
  greenSoft: '#E5F5EE',
  red: '#B42318',
  redSoft: '#FEECEB',
};

function HeaderButton({ label, onPress }) {
  return (
    <Pressable
      accessibilityRole="button"
      hitSlop={8}
      onPress={onPress}
      style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
    >
      <Text style={styles.headerButtonText}>{label}</Text>
    </Pressable>
  );
}

function TestDataRow({ item, onPress }) {
  return (
    <Pressable
      accessibilityRole="button"
      onPress={onPress}
      style={({ pressed }) => [styles.dataRow, pressed && styles.dataRowPressed]}
    >
      <View style={styles.dataRowBody}>
        <View style={styles.dataRowTitleLine}>
          <Text style={styles.dataRowTitle}>{item.title}</Text>
          <View style={[styles.stateChip, item.modified && styles.stateChipModified]}>
            <Text style={[styles.stateChipText, item.modified && styles.stateChipTextModified]}>
              {item.modified ? 'Modified' : 'Default'}
            </Text>
          </View>
        </View>
        <Text style={styles.dataRowSubtitle}>{item.subtitle}</Text>
        <View style={styles.dataRowMetaLine}>
          <Text numberOfLines={1} style={styles.dataRowPreview}>{item.preview}</Text>
          {item.status ? (
            <Text style={[
              styles.dataRowStatus,
              item.statusTone === 'ready' && styles.dataRowStatusReady,
              item.statusTone === 'unavailable' && styles.dataRowStatusUnavailable,
            ]}>
              {item.status}
            </Text>
          ) : null}
        </View>
      </View>
      <Text style={styles.chevron}>›</Text>
    </Pressable>
  );
}

export function TestDataListScreen({ items, modifiedCount, onBack, onEdit, onResetAll }) {
  const groups = ['SDK configuration', 'Payment orders'];
  const insets = useScreenInsets();

  return (
    <View style={styles.screen}>
      <ScrollView contentContainerStyle={{ paddingBottom: insets.bottom + 24 }}>
        <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
          <View style={styles.headerActionRow}>
            <HeaderButton label="‹ Console" onPress={onBack} />
            <HeaderButton label="Reset all" onPress={onResetAll} />
          </View>
          <Text style={styles.headerTitle}>Test data</Text>
          <Text style={styles.headerCopy}>
            Manage every runtime fixture without changing the committed defaults.
          </Text>
          <Text style={styles.modifiedSummary}>
            {modifiedCount === 0 ? 'All inputs use defaults' : `${modifiedCount} modified input${modifiedCount === 1 ? '' : 's'}`}
          </Text>
        </View>
        <View style={styles.listContent}>
          {groups.map((group) => (
            <View key={group} style={styles.group}>
              <Text style={styles.groupTitle}>{group}</Text>
              <View style={styles.groupSurface}>
                {items.filter((item) => item.group === group).map((item) => (
                  <TestDataRow key={item.key} item={item} onPress={() => onEdit(item.key)} />
                ))}
              </View>
            </View>
          ))}
        </View>
      </ScrollView>
      <ScreenStatusBar />
    </View>
  );
}

function EditorButton({ label, onPress, primary = false }) {
  return (
    <Pressable
      accessibilityRole="button"
      onPress={onPress}
      style={({ pressed }) => [
        styles.editorButton,
        primary && styles.editorButtonPrimary,
        pressed && styles.pressed,
      ]}
    >
      <Text style={[styles.editorButtonText, primary && styles.editorButtonTextPrimary]}>
        {label}
      </Text>
    </Pressable>
  );
}

export function TestDataEditorScreen({ item, onBack, onSave }) {
  const insets = useScreenInsets();
  const [draft, setDraft] = useState(item.value);
  const [error, setError] = useState(null);
  const [copied, setCopied] = useState(false);
  const [keyboardVisible, setKeyboardVisible] = useState(false);
  const modified = draft !== item.defaultValue;

  useEffect(() => {
    const showSubscription = Keyboard.addListener('keyboardDidShow', () => setKeyboardVisible(true));
    const hideSubscription = Keyboard.addListener('keyboardDidHide', () => setKeyboardVisible(false));
    return () => {
      showSubscription.remove();
      hideSubscription.remove();
    };
  }, []);

  usePreventRemove(keyboardVisible, () => Keyboard.dismiss());

  const parseDraft = (action) => {
    try {
      const value = JSON.parse(draft);
      if (!value || typeof value !== 'object' || Array.isArray(value)) {
        throw new Error('The input must be a JSON object.');
      }
      setError(null);
      return value;
    } catch (parseError) {
      setError(`${action}: ${parseError.message}`);
      return null;
    }
  };

  const format = () => {
    const value = parseDraft('Cannot format JSON');
    if (value) setDraft(JSON.stringify(value, null, 2));
  };

  const save = () => {
    const value = parseDraft('Cannot save');
    if (value) onSave(JSON.stringify(value, null, 2));
  };

  const copy = async () => {
    await Clipboard.setStringAsync(draft);
    setCopied(true);
    setTimeout(() => setCopied(false), 1400);
  };

  return (
    <View style={styles.editorScreen}>
      <KeyboardAvoidingView
        behavior={Platform.OS === 'ios' ? 'padding' : undefined}
        style={styles.editorKeyboardAvoider}
      >
        <ScrollView
          contentContainerStyle={[styles.editorPage, { paddingBottom: insets.bottom + 24 }]}
          keyboardDismissMode={Platform.OS === 'ios' ? 'interactive' : 'on-drag'}
          keyboardShouldPersistTaps="handled"
        >
          <View style={[styles.editorHeader, { paddingTop: insets.top + 10 }]}>
            <View style={styles.headerActionRow}>
              <HeaderButton label="‹ Test data" onPress={onBack} />
              <View style={[styles.editorModifiedChip, modified && styles.editorModifiedChipActive]}>
                <Text style={[styles.editorModifiedText, modified && styles.editorModifiedTextActive]}>
                  {modified ? 'Modified' : 'Default'}
                </Text>
              </View>
            </View>
            <Text style={styles.editorTitle}>{item.title}</Text>
            <Text style={styles.editorCopy}>{item.subtitle}</Text>
          </View>
          <View style={styles.editorBody}>
            <View style={styles.editorLabelRow}>
              <Text style={styles.editorLabel}>Runtime JSON</Text>
              <View style={styles.editorLabelActions}>
                <Pressable accessibilityRole="button" hitSlop={8} onPress={Keyboard.dismiss}>
                  <Text style={styles.copyAction}>Done</Text>
                </Pressable>
                <Pressable accessibilityRole="button" hitSlop={8} onPress={copy}>
                  <Text style={styles.copyAction}>{copied ? 'Copied' : 'Copy JSON'}</Text>
                </Pressable>
              </View>
            </View>
            <TextInput
              accessibilityLabel={`${item.title} runtime JSON`}
              autoCapitalize="none"
              autoCorrect={false}
              multiline
              onChangeText={(value) => {
                setDraft(value);
                setError(null);
              }}
              scrollEnabled
              selectionColor="#8EAAFF"
              spellCheck={false}
              style={styles.editorInput}
              textAlignVertical="top"
              value={draft}
            />
            {error ? <Text style={styles.editorError}>{error}</Text> : null}
            <View style={styles.editorSecondaryActions}>
              <EditorButton label="Format JSON" onPress={format} />
              <EditorButton
                label="Reset default"
                onPress={() => {
                  setDraft(item.defaultValue);
                  setError(null);
                }}
              />
            </View>
            <EditorButton label="Save changes" onPress={save} primary />
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
      <ScreenStatusBar />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.paper },
  header: { paddingHorizontal: 22, paddingBottom: 24, backgroundColor: colors.navy },
  headerActionRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  headerButton: { minHeight: 36, justifyContent: 'center', paddingHorizontal: 2 },
  headerButtonText: { color: '#B9C8F5', fontSize: 14, fontWeight: '700' },
  headerTitle: { marginTop: 22, color: colors.white, fontSize: 34, lineHeight: 39, fontWeight: '800', letterSpacing: -0.8 },
  headerCopy: { marginTop: 9, maxWidth: 520, color: '#C9D3EA', fontSize: 14, lineHeight: 21 },
  modifiedSummary: { marginTop: 14, color: '#93A4CB', fontSize: 12, fontWeight: '700' },
  listContent: { paddingHorizontal: 16, paddingTop: 4 },
  group: { marginTop: 18 },
  groupTitle: { marginHorizontal: 4, marginBottom: 8, color: colors.muted, fontSize: 13, fontWeight: '700' },
  groupSurface: { overflow: 'hidden', borderWidth: 1, borderColor: colors.line, borderRadius: 16, backgroundColor: colors.white },
  dataRow: { flexDirection: 'row', alignItems: 'center', minHeight: 104, paddingHorizontal: 16, paddingVertical: 14, borderBottomWidth: 1, borderBottomColor: colors.line },
  dataRowPressed: { backgroundColor: '#F4F7FC' },
  dataRowBody: { flex: 1 },
  dataRowTitleLine: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  dataRowTitle: { flex: 1, color: colors.ink, fontSize: 15, fontWeight: '700' },
  dataRowSubtitle: { marginTop: 4, color: colors.muted, fontSize: 12, lineHeight: 17 },
  dataRowMetaLine: { flexDirection: 'row', alignItems: 'center', marginTop: 8, gap: 12 },
  dataRowPreview: { flex: 1, color: '#475467', fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }), fontSize: 10 },
  dataRowStatus: { color: colors.muted, fontSize: 11, fontWeight: '700' },
  dataRowStatusReady: { color: colors.green },
  dataRowStatusUnavailable: { color: colors.red },
  stateChip: { paddingHorizontal: 8, paddingVertical: 4, borderRadius: 99, backgroundColor: '#EEF1F5' },
  stateChipModified: { backgroundColor: colors.blueSoft },
  stateChipText: { color: colors.muted, fontSize: 10, fontWeight: '700' },
  stateChipTextModified: { color: colors.blue },
  chevron: { marginLeft: 12, color: '#98A2B3', fontSize: 28, fontWeight: '300' },
  pressed: { opacity: 0.75 },
  editorScreen: { flex: 1, backgroundColor: colors.navy },
  editorKeyboardAvoider: { flex: 1 },
  editorPage: { flexGrow: 1, backgroundColor: colors.paper },
  editorHeader: { paddingHorizontal: 22, paddingBottom: 18, backgroundColor: colors.navy },
  editorModifiedChip: { paddingHorizontal: 9, paddingVertical: 5, borderRadius: 99, backgroundColor: '#22345E' },
  editorModifiedChipActive: { backgroundColor: '#324D91' },
  editorModifiedText: { color: '#B9C8F5', fontSize: 11, fontWeight: '700' },
  editorModifiedTextActive: { color: colors.white },
  editorTitle: { marginTop: 18, color: colors.white, fontSize: 25, lineHeight: 31, fontWeight: '800', letterSpacing: -0.4 },
  editorCopy: { marginTop: 5, color: '#C9D3EA', fontSize: 13, lineHeight: 19 },
  editorBody: { padding: 16, backgroundColor: colors.paper },
  editorLabelRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginBottom: 8 },
  editorLabelActions: { flexDirection: 'row', alignItems: 'center', gap: 18 },
  editorLabel: { color: colors.muted, fontSize: 12, fontWeight: '700' },
  copyAction: { color: colors.blue, fontSize: 12, fontWeight: '700' },
  editorInput: { minHeight: 360, maxHeight: 560, padding: 14, borderRadius: 12, backgroundColor: colors.navy, color: '#DDE6FF', fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }), fontSize: 12, lineHeight: 18 },
  editorError: { marginTop: 9, color: colors.red, fontSize: 12, lineHeight: 18, fontWeight: '600' },
  editorSecondaryActions: { flexDirection: 'row', gap: 10, marginTop: 12 },
  editorButton: { flex: 1, minHeight: 44, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 14, borderWidth: 1, borderColor: '#B9C7EA', borderRadius: 10, backgroundColor: colors.white },
  editorButtonPrimary: { flex: 0, marginTop: 10, borderColor: colors.blue, backgroundColor: colors.blue },
  editorButtonText: { color: '#274786', fontSize: 13, fontWeight: '700' },
  editorButtonTextPrimary: { color: colors.white },
});
