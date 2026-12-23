import { useEffect, useState } from 'react';
import {
  ActivityIndicator,
  Image,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  View,
} from 'react-native';
import { ActionButton } from '../components/ActionButton';
import { GatewayRail } from '../components/GatewayRail';
import { RawResponsePanel } from '../components/RawResponsePanel';
import { ScreenStatusBar, useScreenInsets } from '../components/ScreenStatusBar';
import { DEFAULT_PAYMENT_ORDER_JSON, GATEWAYS } from '../data/demoData';
import { palette } from '../theme/demoTheme';

export function PaymentConsoleScreen({
  events,
  gatewayReport,
  gatewayReportJson,
  gatewayReportJsonError,
  gatewayStatusError,
  hostBackPressCount,
  hostConsumesBack,
  isRefreshing,
  juspayCallError,
  juspayCallState,
  juspayLastRequest,
  juspayMessage,
  juspayResult,
  juspayState,
  lastResult,
  listenerReady,
  modifiedTestDataCount,
  onClearEvents,
  onClearSdkLogs,
  onChangeHostConsumesBack,
  onConfigureJuspay,
  onEditGateway,
  onLoadInstalledUpiApps,
  onOpenTestData,
  onRefreshGatewayStatus,
  onStartPayment,
  operation,
  paymentInFlight,
  paymentOrderInputs,
  sdkLogs,
  upiAppIcons,
  upiApps,
  upiAppsJson,
  upiAppsJsonError,
  upiAppsError,
  upiAppsState,
}) {
  const insets = useScreenInsets();
  const readyGatewayCount = gatewayReport?.available?.length ?? 0;
  const latestEvents = events.slice().reverse();
  const latestSdkLogs = sdkLogs.slice().reverse();
  // The icons that didn't load, by package: the file is in the app's cache, which the system may clear. Each scan
  // gives a new map of icons, even one with the same URIs, and so starts with none failed.
  const [failedUpiAppIcons, setFailedUpiAppIcons] = useState({});
  useEffect(() => setFailedUpiAppIcons({}), [upiAppIcons]);

  return (
    <View style={styles.screen}>
      <ScrollView contentContainerStyle={[styles.content, { paddingBottom: insets.bottom + 56 }]}>
        <View style={[styles.hero, { paddingTop: insets.top + 24 }]}>
          <View style={styles.heroTopline}>
            <Text style={styles.productName}>Lokal Payment SDK</Text>
            <Text style={styles.platform}>{Platform.OS}</Text>
          </View>
          <Text style={styles.heroTitle}>Payment rails console</Text>
          <Text style={styles.heroCopy}>
            One Expo surface for inspecting every selected KMP gateway, launching its sample flow,
            and reading the native event contract.
          </Text>
          <View style={styles.heroMetrics}>
            <View><Text style={styles.metricValue}>{readyGatewayCount}</Text><Text style={styles.metricLabel}>ready now</Text></View>
            <View style={styles.metricDivider} />
            <View><Text style={styles.metricValue}>{GATEWAYS.length}</Text><Text style={styles.metricLabel}>configured</Text></View>
            <View style={styles.metricDivider} />
            <View><Text style={styles.metricValue}>{events.length}</Text><Text style={styles.metricLabel}>events seen</Text></View>
          </View>
        </View>

        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <View>
              <Text style={styles.sectionTitle}>Runtime controls</Text>
              <Text style={styles.sectionCopy}>Prepare the host before opening a payment flow.</Text>
            </View>
            {isRefreshing ? <ActivityIndicator color={palette.blue} /> : null}
          </View>
          <View style={styles.controlStrip}>
            <ActionButton secondary onPress={onRefreshGatewayStatus} disabled={isRefreshing}>Refresh status</ActionButton>
            <ActionButton secondary onPress={onConfigureJuspay} disabled={juspayState === 'configuring'}>Configure Juspay</ActionButton>
            <ActionButton secondary onPress={onLoadInstalledUpiApps} disabled={upiAppsState === 'loading'}>Scan UPI apps</ActionButton>
          </View>
          <View style={[
            styles.notice,
            juspayState === 'ready' && styles.noticeSuccess,
            (juspayState === 'failed' || juspayState === 'invalid_input') && styles.noticeError,
          ]}>
            <Text style={styles.noticeTitle}>Juspay initialization · {juspayState.replaceAll('_', ' ')}</Text>
            <Text style={styles.noticeBody}>{juspayMessage}</Text>
          </View>
          <RawResponsePanel
            method="LokalPayment.juspayConfigure()"
            request={juspayLastRequest ?? undefined}
            value={juspayResult}
            error={juspayCallError}
            loading={juspayCallState === 'loading'}
            resolved={juspayCallState === 'resolved'}
            emptyMessage="Run “Configure Juspay” to inspect the Promise result returned across the native bridge."
          />
          {gatewayStatusError ? <Text style={styles.inlineError}>Gateway status failed: {gatewayStatusError}</Text> : null}
          <RawResponsePanel
            method="LokalPayment.gatewayStatus()"
            value={gatewayReport}
            error={gatewayStatusError}
            loading={isRefreshing}
            emptyMessage="Run “Refresh status” to inspect the complete value returned across the native bridge."
          />
          <RawResponsePanel
            method="LokalPayment.gatewayStatusJson()"
            value={gatewayReportJson}
            error={gatewayReportJsonError}
            loading={isRefreshing}
            emptyMessage="Run “Refresh status” to inspect the report as the backend receives it."
          />
        </View>

        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <View style={styles.testDataHeadingCopy}>
              <Text style={styles.sectionTitle}>Test data</Text>
              <Text style={styles.sectionCopy}>
                Edit SDK configuration and every payment fixture in a focused workspace.
              </Text>
            </View>
            <View style={styles.modifiedCountChip}>
              <Text style={styles.modifiedCountText}>
                {modifiedTestDataCount === 0 ? 'Defaults' : `${modifiedTestDataCount} modified`}
              </Text>
            </View>
          </View>
          <ActionButton secondary onPress={onOpenTestData}>Manage test data</ActionButton>
        </View>

        {Platform.OS === 'android' ? (
          <View style={styles.section}>
            <View style={styles.sectionHeading}>
              <View style={styles.sectionHeadingCopy}>
                <Text style={styles.sectionTitle}>Host back handler</Text>
                <Text style={styles.sectionCopy}>
                  Registers a BackHandler listener that consumes every back press, like a host
                  app with its own back handling. A gateway's own screen should still get the
                  press while a payment is open.
                </Text>
              </View>
              <Switch
                accessibilityLabel="Host consumes back press"
                onValueChange={onChangeHostConsumesBack}
                value={hostConsumesBack}
              />
            </View>
            <Text style={styles.sectionCopy}>
              Back presses consumed by the host: {hostBackPressCount}
            </Text>
          </View>
        ) : null}

        <View style={styles.section}>
          <Text style={styles.sectionTitle}>Gateway runs</Text>
          <Text style={styles.sectionCopy}>
            Each gateway uses its saved runtime fixture. Payment buttons unlock only when the KMP
            registry reports the gateway as ready.
          </Text>
          <View style={styles.gatewayList}>
            {GATEWAYS.map((gateway) => (
              <GatewayRail
                key={gateway.code}
                gateway={gateway}
                listenerReady={listenerReady}
                modified={paymentOrderInputs[gateway.code] !== DEFAULT_PAYMENT_ORDER_JSON[gateway.code]}
                onEdit={() => onEditGateway(gateway.code)}
                onStart={onStartPayment}
                orderInput={paymentOrderInputs[gateway.code]}
                paymentInFlight={paymentInFlight}
                report={gatewayReport}
              />
            ))}
          </View>
        </View>

        <View style={styles.section}>
          <Text style={styles.sectionTitle}>Current operation</Text>
          <Text style={styles.sectionCopy}>The terminal result is correlated by operation ID.</Text>
          <View style={styles.operationPanel}>
            {operation ? (
              <>
                <View style={styles.operationLine}>
                  <Text style={styles.operationGateway}>{operation.gateway}</Text>
                  <Text style={styles.operationState}>{operation.state}</Text>
                </View>
                <RawResponsePanel
                  method="LokalPayment.pay()"
                  request={operation.request}
                  value={operation.id}
                  error={operation.error}
                  loading={operation.state === 'starting'}
                  resolved={operation.id !== null}
                  emptyMessage="The SDK has not returned an operation ID."
                />
                {lastResult ? (
                  <RawResponsePanel
                    method="Latest terminal event"
                    value={lastResult}
                    defaultExpanded
                    emptyMessage="No terminal event received yet."
                  />
                ) : (
                  <Text style={styles.emptyCopy}>
                    {operation.state === 'failed_to_start'
                      ? 'No payment event: the SDK call failed before an operation started.'
                      : 'Waiting for a terminal native event.'}
                  </Text>
                )}
              </>
            ) : (
              <Text style={styles.emptyCopy}>Choose a ready gateway to start a test operation.</Text>
            )}
          </View>
        </View>

        <View style={styles.section}>
          <View style={styles.sectionHeading}>
            <View>
              <Text style={styles.sectionTitle}>Installed UPI apps</Text>
              <Text style={styles.sectionCopy}>Native discovery from the current device.</Text>
            </View>
            {upiAppsState === 'loading' ? <ActivityIndicator color={palette.blue} /> : null}
          </View>
          {upiAppsState === 'idle' ? <Text style={styles.emptyCopy}>Run “Scan UPI apps” to inspect this device.</Text> : null}
          {upiAppsState === 'failed' ? <Text style={styles.inlineError}>{upiAppsError}</Text> : null}
          {upiAppsState === 'loaded' && upiApps.length === 0 ? <Text style={styles.emptyCopy}>No UPI apps were detected.</Text> : null}
          {upiApps.map((app, index) => (
            <View key={app.packageName ?? app.urlScheme ?? index} style={styles.upiAppRow}>
              {/* LokalPayment.upiAppIcon(): the app's own icon on Android. Without one, as on iOS, its first letter. */}
              {upiAppIcons[app.packageName] && !failedUpiAppIcons[app.packageName] ? (
                <Image
                  source={{ uri: upiAppIcons[app.packageName] }}
                  style={styles.upiAppIcon}
                  onError={() => setFailedUpiAppIcons((failed) => ({ ...failed, [app.packageName]: true }))}
                />
              ) : (
                <View style={[styles.upiAppIcon, styles.upiAppMonogram]}>
                  {/* The first character whole: a name can start with one that is two UTF-16 units, as an emoji is. */}
                  <Text style={styles.upiAppMonogramText}>{(Array.from(app.displayName)[0] ?? '').toUpperCase()}</Text>
                </View>
              )}
              <View style={styles.upiAppText}>
                <Text style={styles.upiAppName}>{app.displayName}</Text>
                <Text selectable style={styles.upiAppMeta}>{app.packageName ?? 'no package'} · {app.urlScheme ?? 'no URL scheme'} · {app.supports.join(' + ')}</Text>
              </View>
            </View>
          ))}
          <RawResponsePanel
            method="LokalPayment.installedUpiApps()"
            value={upiAppsState === 'loaded' ? upiApps : null}
            error={upiAppsError}
            loading={upiAppsState === 'loading'}
            emptyMessage="Run “Scan UPI apps” to inspect the complete array returned across the native bridge."
          />
          <RawResponsePanel
            method="LokalPayment.installedUpiAppsJson()"
            value={upiAppsJson}
            error={upiAppsJsonError}
            loading={upiAppsState === 'loading'}
            emptyMessage="Run “Scan UPI apps” to inspect the apps as the backend receives them."
          />
        </View>

        <View style={[styles.section, styles.eventSection]}>
          <View style={styles.sectionHeading}>
            <View style={styles.sectionHeadingCopy}>
              <Text style={styles.sectionTitle}>KMP SDK logs</Text>
              <Text style={styles.sectionCopy}>The Expo consumer implements LokalLogger; newest first, retaining 30 entries.</Text>
            </View>
            {sdkLogs.length > 0 ? (
              <Pressable accessibilityRole="button" onPress={onClearSdkLogs}>
                <Text style={styles.clearAction}>Clear</Text>
              </Pressable>
            ) : null}
          </View>
          {latestSdkLogs.length === 0 ? (
            <Text style={styles.emptyCopy}>Logger installed; no KMP SDK messages received yet.</Text>
          ) : latestSdkLogs.map((log, index) => (
            <View key={`${log.receivedAt}-${index}`} style={styles.eventRow}>
              <View style={styles.eventMetaLine}>
                <Text style={styles.eventType}>{log.level}</Text>
                <Text style={styles.eventGateway}>{log.tag ?? 'payment-sdk'}</Text>
              </View>
              <Text selectable style={styles.eventOperationId}>{log.receivedAt}</Text>
              <Text selectable style={styles.eventPayload}>{log.message}</Text>
              {log.error || log.extras ? (
                <RawResponsePanel
                  method="Log details"
                  value={{ error: log.error, extras: log.extras }}
                  emptyMessage="No structured log details."
                />
              ) : null}
            </View>
          ))}
        </View>

        <View style={[styles.section, styles.eventSection]}>
          <View style={styles.sectionHeading}>
            <View style={styles.sectionHeadingCopy}>
              <Text style={styles.sectionTitle}>Native event stream</Text>
              <Text style={styles.sectionCopy}>Newest first; retaining the latest 30 events.</Text>
            </View>
            {events.length > 0 ? (
              <Pressable accessibilityRole="button" onPress={onClearEvents}>
                <Text style={styles.clearAction}>Clear</Text>
              </Pressable>
            ) : null}
          </View>
          {latestEvents.length === 0 ? (
            <Text style={styles.emptyCopy}>Listener {listenerReady ? 'ready' : 'starting'}; no payment events received yet.</Text>
          ) : latestEvents.map((event, index) => (
            <View key={`${event.operationId}-${event.event.type}-${index}`} style={styles.eventRow}>
              <View style={styles.eventMetaLine}>
                <Text style={styles.eventType}>{event.event.type}</Text>
                <Text style={styles.eventGateway}>{event.gateway}</Text>
              </View>
              <Text selectable style={styles.eventOperationId}>{event.operationId}</Text>
              <RawResponsePanel
                method="Event payload"
                value={event}
                emptyMessage="No event payload."
              />
            </View>
          ))}
        </View>
        <Text style={styles.footer}>Demo payloads are development fixtures. Validate every terminal result with your backend.</Text>
      </ScrollView>
      <ScreenStatusBar />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: palette.paper },
  content: {},
  hero: { paddingHorizontal: 24, paddingBottom: 28, backgroundColor: palette.navy },
  heroTopline: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  productName: { color: '#B9C8F5', fontSize: 14, fontWeight: '600' },
  platform: { paddingHorizontal: 10, paddingVertical: 5, borderRadius: 99, overflow: 'hidden', backgroundColor: '#22345E', color: '#E6ECFF', fontSize: 12, fontWeight: '700', textTransform: 'capitalize' },
  heroTitle: { marginTop: 28, maxWidth: 330, color: palette.white, fontSize: 38, lineHeight: 42, fontWeight: '800', letterSpacing: -1.2 },
  heroCopy: { marginTop: 14, maxWidth: 540, color: '#C9D3EA', fontSize: 15, lineHeight: 23 },
  heroMetrics: { marginTop: 26, flexDirection: 'row', alignItems: 'center' },
  metricValue: { color: palette.white, fontSize: 22, fontWeight: '800' },
  metricLabel: { marginTop: 2, color: '#93A4CB', fontSize: 12 },
  metricDivider: { width: 1, height: 32, marginHorizontal: 22, backgroundColor: '#34466D' },
  section: { marginHorizontal: 16, marginTop: 16, padding: 18, borderWidth: 1, borderColor: palette.line, borderRadius: 18, backgroundColor: palette.white },
  sectionHeading: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 12 },
  sectionHeadingCopy: { flex: 1 },
  sectionTitle: { color: palette.ink, fontSize: 20, lineHeight: 25, fontWeight: '700', letterSpacing: -0.35 },
  sectionCopy: { marginTop: 4, maxWidth: 430, color: palette.muted, fontSize: 13, lineHeight: 19 },
  controlStrip: { marginTop: 16, gap: 9 },
  testDataHeadingCopy: { flex: 1 },
  modifiedCountChip: { paddingHorizontal: 9, paddingVertical: 5, borderRadius: 99, backgroundColor: palette.blueSoft },
  modifiedCountText: { color: palette.blue, fontSize: 11, fontWeight: '700' },
  notice: { marginTop: 14, padding: 13, borderLeftWidth: 3, borderLeftColor: palette.amber, backgroundColor: palette.amberSoft },
  noticeSuccess: { borderLeftColor: palette.green, backgroundColor: palette.greenSoft },
  noticeError: { borderLeftColor: palette.red, backgroundColor: palette.redSoft },
  noticeTitle: { color: palette.ink, fontSize: 13, fontWeight: '700' },
  noticeBody: { marginTop: 4, color: '#475467', fontSize: 12, lineHeight: 18 },
  gatewayList: { marginTop: 14 },
  operationPanel: { marginTop: 14, padding: 14, borderRadius: 12, backgroundColor: '#F1F4F9' },
  operationLine: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 12 },
  operationGateway: { flex: 1, color: palette.ink, fontSize: 14, fontWeight: '700' },
  operationState: { color: palette.blue, fontSize: 12, fontWeight: '700' },
  emptyCopy: { marginTop: 12, color: palette.muted, fontSize: 13, lineHeight: 19 },
  inlineError: { marginTop: 12, color: palette.red, fontSize: 12, lineHeight: 18, fontWeight: '600' },
  upiAppRow: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: palette.line },
  upiAppIcon: { width: 40, height: 40, borderRadius: 9 },
  upiAppMonogram: { alignItems: 'center', justifyContent: 'center', backgroundColor: palette.blueSoft },
  upiAppMonogramText: { color: palette.blue, fontSize: 16, fontWeight: '700' },
  upiAppText: { flex: 1 },
  upiAppName: { color: palette.ink, fontSize: 14, fontWeight: '700' },
  upiAppMeta: { marginTop: 3, color: palette.muted, fontSize: 11 },
  eventSection: { backgroundColor: '#FBFCFE' },
  clearAction: { paddingVertical: 4, color: palette.blue, fontSize: 13, fontWeight: '700' },
  eventRow: { marginTop: 14, paddingTop: 14, borderTopWidth: 1, borderTopColor: palette.line },
  eventMetaLine: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  eventType: { color: palette.ink, fontSize: 13, fontWeight: '800' },
  eventGateway: { color: palette.blue, fontSize: 11, fontWeight: '700' },
  eventOperationId: { marginTop: 4, color: palette.muted, fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }), fontSize: 9 },
  eventPayload: { marginTop: 8, color: '#344054', fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }), fontSize: 10, lineHeight: 15 },
  footer: { marginTop: 24, marginHorizontal: 30, color: '#7B8495', fontSize: 11, lineHeight: 17, textAlign: 'center' },
});
