import { useEffect, useMemo, useRef, useState } from 'react';
import { BackHandler } from 'react-native';
import { NavigationContainer } from '@react-navigation/native';
import { createNativeStackNavigator } from '@react-navigation/native-stack';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { LokalPayment } from '@lokal-dev/react-native-payment';
import { LokalCore, LokalLogger } from '@lokal-dev/react-native-core';
import {
  DEFAULT_JUSPAY_CONFIGURE_JSON,
  DEFAULT_PAYMENT_ORDER_JSON,
  GATEWAYS,
  TERMINAL_EVENT_TYPES,
} from './data/demoData';
import { loadTestData, storeTestData } from './data/testDataStore';
import {
  bridgeStatus,
  configurePreview,
  describeError,
  parseJsonObject,
  paymentOrderPreview,
} from './utils/demoUtils';
import { PaymentConsoleScreen } from './screens/PaymentConsoleScreen';
import { TestDataEditorScreen, TestDataListScreen } from './screens/TestDataScreens';

const Stack = createNativeStackNavigator();

export default function App() {
  const activeOperationRef = useRef(null);
  const paymentInFlightRef = useRef(false);
  const paymentStartPendingRef = useRef(false);
  const earlyTerminalEventsRef = useRef(new Map());
  const upiScanRef = useRef(0);
  // Read once, before the first draw, so a relaunch opens on what the tester saved.
  const [savedTestData] = useState(loadTestData);
  const [juspayConfigureInput, setJuspayConfigureInput] = useState(
    savedTestData.juspayConfigureInput,
  );
  const [paymentOrderInputs, setPaymentOrderInputs] = useState(savedTestData.paymentOrderInputs);
  const [listenerReady, setListenerReady] = useState(false);
  const [gatewayReport, setGatewayReport] = useState(null);
  const [gatewayReportJson, setGatewayReportJson] = useState(null);
  const [gatewayReportJsonError, setGatewayReportJsonError] = useState(null);
  const [gatewayStatusError, setGatewayStatusError] = useState(null);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [juspayState, setJuspayState] = useState('idle');
  const [juspayMessage, setJuspayMessage] = useState(
    'Tap “Configure Juspay” before opening a Juspay payment.',
  );
  const [juspayLastRequest, setJuspayLastRequest] = useState(null);
  const [juspayCallState, setJuspayCallState] = useState('idle');
  const [juspayCallError, setJuspayCallError] = useState(null);
  const [juspayResult, setJuspayResult] = useState(undefined);
  const [operation, setOperation] = useState(null);
  const [paymentInFlight, setPaymentInFlight] = useState(false);
  const [lastResult, setLastResult] = useState(null);
  const [events, setEvents] = useState([]);
  const [sdkLogs, setSdkLogs] = useState([]);
  const [upiAppsState, setUpiAppsState] = useState('idle');
  const [upiApps, setUpiApps] = useState([]);
  const [upiAppsJson, setUpiAppsJson] = useState(null);
  const [upiAppsJsonError, setUpiAppsJsonError] = useState(null);
  const [upiAppsError, setUpiAppsError] = useState(null);
  const [upiAppIcons, setUpiAppIcons] = useState({});
  const [hostConsumesBack, setHostConsumesBack] = useState(false);
  const [hostBackPressCount, setHostBackPressCount] = useState(0);

  // Stands in for a host app with its own back handler, to check that a gateway's own UI
  // still receives the back press while a payment is open.
  useEffect(() => {
    if (!hostConsumesBack) return undefined;
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      setHostBackPressCount((count) => count + 1);
      return true;
    });
    return () => subscription.remove();
  }, [hostConsumesBack]);

  const testDataItems = useMemo(() => {
    const juspayStatus = bridgeStatus(gatewayReport, 'juspay');
    return [
      {
        key: 'juspay-configure',
        group: 'SDK configuration',
        title: 'Juspay initialization',
        subtitle: 'initPayload and tenantId',
        preview: configurePreview(juspayConfigureInput),
        value: juspayConfigureInput,
        defaultValue: DEFAULT_JUSPAY_CONFIGURE_JSON,
        modified: juspayConfigureInput !== DEFAULT_JUSPAY_CONFIGURE_JSON,
        status: juspayStatus.label,
        statusTone: juspayStatus.tone,
      },
      ...GATEWAYS.map((gateway) => {
        const status = bridgeStatus(gatewayReport, gateway.code);
        const value = paymentOrderInputs[gateway.code];
        return {
          key: `order:${gateway.code}`,
          gatewayCode: gateway.code,
          group: 'Payment orders',
          title: gateway.name,
          subtitle: gateway.mode,
          preview: paymentOrderPreview(value),
          value,
          defaultValue: DEFAULT_PAYMENT_ORDER_JSON[gateway.code],
          modified: value !== DEFAULT_PAYMENT_ORDER_JSON[gateway.code],
          status: status.label,
          statusTone: status.tone,
        };
      }),
    ];
  }, [gatewayReport, juspayConfigureInput, paymentOrderInputs]);

  const modifiedTestDataCount = testDataItems.filter((item) => item.modified).length;
  // The file is written here and on reset only, never at launch: after a launch that
  // couldn't read it, the screen shows defaults, and writing those would remove the file.
  const saveTestData = (item, value) => {
    const isConfigure = item.key === 'juspay-configure';
    const nextConfigure = isConfigure ? value : juspayConfigureInput;
    const nextOrders = isConfigure
      ? paymentOrderInputs
      : { ...paymentOrderInputs, [item.gatewayCode]: value };
    setJuspayConfigureInput(nextConfigure);
    setPaymentOrderInputs(nextOrders);
    storeTestData(nextConfigure, nextOrders);
  };

  const resetAllTestData = () => {
    const orders = { ...DEFAULT_PAYMENT_ORDER_JSON };
    setJuspayConfigureInput(DEFAULT_JUSPAY_CONFIGURE_JSON);
    setPaymentOrderInputs(orders);
    storeTestData(DEFAULT_JUSPAY_CONFIGURE_JSON, orders);
  };

  const refreshGatewayStatus = async () => {
    setIsRefreshing(true);
    setGatewayStatusError(null);
    setGatewayReportJsonError(null);
    try {
      setGatewayReport(await LokalPayment.gatewayStatus());
    } catch (error) {
      setGatewayStatusError(describeError(error));
    }
    // Its own call with its own error: a failure here says nothing about gatewayStatus().
    try {
      setGatewayReportJson(await LokalPayment.gatewayStatusJson());
    } catch (error) {
      setGatewayReportJsonError(describeError(error));
    } finally {
      setIsRefreshing(false);
    }
  };

  const configureJuspay = async () => {
    let request;
    try {
      request = parseJsonObject(juspayConfigureInput, 'The configure input');
    } catch (error) {
      const message = `SDK not called: ${describeError(error)}`;
      setJuspayState('invalid_input');
      setJuspayMessage(message);
      return;
    }

    setJuspayLastRequest(request);
    setJuspayState('configuring');
    setJuspayMessage('Initializing HyperSDK…');
    setJuspayCallState('loading');
    setJuspayCallError(null);
    setJuspayResult(undefined);
    try {
      const result = await LokalPayment.juspayConfigure(
        request.initPayload,
        request.tenantId ?? null,
      );
      setJuspayResult(result);
      setJuspayCallState('resolved');
      setJuspayState('ready');
      setJuspayMessage('HyperSDK is initialized and ready for a sandbox payment.');
    } catch (error) {
      const message = describeError(error);
      setJuspayCallError(message);
      setJuspayCallState('failed');
      setJuspayState('failed');
      setJuspayMessage(message);
    } finally {
      await refreshGatewayStatus();
    }
  };

  const loadInstalledUpiApps = async () => {
    // The button is free again once the list is in, while the icons are still loading. A scan started then is
    // the one whose icons count, so an earlier scan's icons are dropped when they arrive after it began.
    const scan = ++upiScanRef.current;
    setUpiAppsState('loading');
    setUpiAppsError(null);
    setUpiAppsJson(null);
    setUpiAppsJsonError(null);
    // Its own call with its own error: a failure here doesn't make the scan a failed one.
    try {
      setUpiAppsJson(await LokalPayment.installedUpiAppsJson());
    } catch (error) {
      setUpiAppsJsonError(describeError(error));
    }
    setUpiAppIcons({});
    try {
      const apps = await LokalPayment.installedUpiApps();
      setUpiApps(apps);
      setUpiAppsState('loaded');
      // The icons come after the list, one call an app. An app without one (every app on iOS) keeps its letter.
      const icons = await Promise.all(apps.map((app) => LokalPayment.upiAppIcon(app).catch(() => null)));
      if (scan !== upiScanRef.current) return;
      setUpiAppIcons(Object.fromEntries(
        apps.flatMap((app, index) => (app.packageName && icons[index] ? [[app.packageName, icons[index]]] : [])),
      ));
    } catch (error) {
      setUpiAppsError(describeError(error));
      setUpiAppsState('failed');
    }
  };

  const startPayment = async (gateway, order) => {
    if (paymentInFlightRef.current) return;
    paymentInFlightRef.current = true;
    setPaymentInFlight(true);
    activeOperationRef.current = null;
    paymentStartPendingRef.current = true;
    earlyTerminalEventsRef.current.clear();
    setLastResult(null);
    setOperation({ gateway: gateway.code, id: null, state: 'starting', request: order, error: null });
    try {
      const operationId = await LokalPayment.pay(order);
      paymentStartPendingRef.current = false;
      const earlyTerminalEvent = earlyTerminalEventsRef.current.get(operationId);
      earlyTerminalEventsRef.current.clear();
      if (earlyTerminalEvent) {
        paymentInFlightRef.current = false;
        setPaymentInFlight(false);
        setLastResult(earlyTerminalEvent);
        setOperation({
          gateway: gateway.code,
          id: operationId,
          state: earlyTerminalEvent.event.type,
          request: order,
          error: null,
        });
      } else {
        activeOperationRef.current = operationId;
        setOperation({
          gateway: gateway.code,
          id: operationId,
          state: 'processing',
          request: order,
          error: null,
        });
      }
    } catch (error) {
      const message = describeError(error);
      paymentInFlightRef.current = false;
      setPaymentInFlight(false);
      paymentStartPendingRef.current = false;
      earlyTerminalEventsRef.current.clear();
      setOperation({
        gateway: gateway.code,
        id: null,
        state: 'failed_to_start',
        request: order,
        error: message,
      });
    }
  };

  useEffect(() => {
    const appendSdkLog = (entry) => {
      setSdkLogs((current) => [
        ...current.slice(-29),
        { ...entry, receivedAt: new Date().toISOString() },
      ]);
    };
    const shouldPrint = () => true;
    const sdkLogger = LokalLogger.create();
    const loggerSubscriptions = [
      sdkLogger.onDebug(({ forceLog, message }) => {
        if (!shouldPrint(forceLog)) return;
        console.debug(`[LokalPayment] ${message}`);
        appendSdkLog({ level: 'debug', message });
      }),
      sdkLogger.onInfo(({ forceLog, message }) => {
        if (!shouldPrint(forceLog)) return;
        console.info(`[LokalPayment] ${message}`);
        appendSdkLog({ level: 'info', message });
      }),
      sdkLogger.onWarn(({ forceLog, message }) => {
        if (!shouldPrint(forceLog)) return;
        console.warn(`[LokalPayment] ${message}`);
        appendSdkLog({ level: 'warning', message });
      }),
      sdkLogger.onError(({ error, tag, forceLog, message }) => {
        if (!shouldPrint(forceLog)) return;
        console.error(`[LokalPayment]${tag ? ` [${tag}]` : ''} ${message}`, error);
        appendSdkLog({ level: 'error', message, tag, error });
      }),
      sdkLogger.onNonFatal(({ error, extras, message }) => {
        console.error(`[LokalPayment] Non-fatal: ${message}`, { error, extras });
        appendSdkLog({ level: 'non_fatal', message, error, extras });
      }),
    ];
    LokalCore.setLogger(sdkLogger);

    const subscription = LokalPayment.addListener((event) => {
      setEvents((current) => [...current.slice(-29), event]);
      if (!TERMINAL_EVENT_TYPES.has(event.event.type)) return;
      if (event.operationId !== activeOperationRef.current) {
        if (paymentStartPendingRef.current) {
          earlyTerminalEventsRef.current.set(event.operationId, event);
        }
        return;
      }
      setLastResult(event);
      setOperation((current) => current
        ? { ...current, state: event.event.type }
        : { gateway: event.gateway, id: event.operationId, state: event.event.type });
      activeOperationRef.current = null;
      paymentInFlightRef.current = false;
      setPaymentInFlight(false);
    });
    setListenerReady(true);
    refreshGatewayStatus();
    return () => {
      subscription.remove();
      LokalCore.setLogger(null);
      loggerSubscriptions.forEach((loggerSubscription) => loggerSubscription.remove());
      sdkLogger.destroy();
    };
  }, []);

  return (
    <SafeAreaProvider>
      <NavigationContainer>
        <Stack.Navigator screenOptions={{ headerShown: false }}>
          <Stack.Screen name="Console">
            {({ navigation }) => (
              <PaymentConsoleScreen
                events={events}
                gatewayReport={gatewayReport}
                gatewayReportJson={gatewayReportJson}
                gatewayReportJsonError={gatewayReportJsonError}
                gatewayStatusError={gatewayStatusError}
                hostBackPressCount={hostBackPressCount}
                hostConsumesBack={hostConsumesBack}
                isRefreshing={isRefreshing}
                juspayCallError={juspayCallError}
                juspayCallState={juspayCallState}
                juspayLastRequest={juspayLastRequest}
                juspayMessage={juspayMessage}
                juspayResult={juspayResult}
                juspayState={juspayState}
                lastResult={lastResult}
                listenerReady={listenerReady}
                modifiedTestDataCount={modifiedTestDataCount}
                onClearEvents={() => setEvents([])}
                onClearSdkLogs={() => setSdkLogs([])}
                onConfigureJuspay={configureJuspay}
                onChangeHostConsumesBack={setHostConsumesBack}
                onEditGateway={(gatewayCode) => navigation.navigate('Editor', { itemKey: `order:${gatewayCode}` })}
                onLoadInstalledUpiApps={loadInstalledUpiApps}
                onOpenTestData={() => navigation.navigate('TestData')}
                onRefreshGatewayStatus={refreshGatewayStatus}
                onStartPayment={startPayment}
                operation={operation}
                paymentInFlight={paymentInFlight}
                paymentOrderInputs={paymentOrderInputs}
                sdkLogs={sdkLogs}
                upiAppIcons={upiAppIcons}
                upiApps={upiApps}
                upiAppsJson={upiAppsJson}
                upiAppsJsonError={upiAppsJsonError}
                upiAppsError={upiAppsError}
                upiAppsState={upiAppsState}
              />
            )}
          </Stack.Screen>
          <Stack.Screen name="TestData">
            {({ navigation }) => (
              <TestDataListScreen
                items={testDataItems}
                modifiedCount={modifiedTestDataCount}
                onBack={navigation.goBack}
                onEdit={(itemKey) => navigation.navigate('Editor', { itemKey })}
                onResetAll={resetAllTestData}
              />
            )}
          </Stack.Screen>
          <Stack.Screen name="Editor">
            {({ navigation, route }) => {
              const item = testDataItems.find((candidate) => candidate.key === route.params?.itemKey);
              if (!item) return null;
              return (
                <TestDataEditorScreen
                  key={item.key}
                  item={item}
                  onBack={navigation.goBack}
                  onSave={(value) => {
                    saveTestData(item, value);
                    navigation.goBack();
                  }}
                />
              );
            }}
          </Stack.Screen>
        </Stack.Navigator>
      </NavigationContainer>
    </SafeAreaProvider>
  );
}
