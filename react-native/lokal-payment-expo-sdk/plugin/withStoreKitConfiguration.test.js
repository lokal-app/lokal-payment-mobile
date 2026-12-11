const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const test = require('node:test');

const storeKit = require('./build/ios/withStoreKitConfiguration');

const SCHEME = [
  '<Scheme>',
  '   <LaunchAction>',
  '      <StoreKitConfigurationFileReference',
  '         identifier = "../../Old/Products.storekit">',
  '      </StoreKitConfigurationFileReference>',
  '   </LaunchAction>',
  '</Scheme>',
  '',
].join('\n');

test('storeKitConfiguration is opt-in and must be a .storekit path', () => {
  assert.equal(storeKit.readStoreKitConfigurationPath(undefined), undefined);
  assert.equal(
    storeKit.readStoreKitConfigurationPath('  ./Products.storekit  '),
    './Products.storekit',
  );
  assert.throws(() => storeKit.readStoreKitConfigurationPath(42), /\.storekit file/);
  assert.throws(() => storeKit.readStoreKitConfigurationPath('./Products.json'), /\.storekit file/);
});

test('scheme identifier is relative to the folder containing the scheme', () => {
  const schemeDir = '/app/ios/App.xcodeproj/xcshareddata/xcschemes';
  assert.equal(
    storeKit.storeKitSchemeIdentifier(schemeDir, '/app/Products.storekit'),
    '../../../../Products.storekit',
  );
  assert.equal(
    storeKit.storeKitSchemeIdentifier(schemeDir, '/app/config/Products.storekit'),
    '../../../../config/Products.storekit',
  );
});

test('scheme reference is idempotent and replaces an older selection', () => {
  const once = storeKit.setStoreKitConfigurationReference(SCHEME, '../../../Products.storekit');
  const twice = storeKit.setStoreKitConfigurationReference(once, '../../../Products.storekit');

  assert.equal(twice, once);
  assert.doesNotMatch(once, /Old\/Products\.storekit/);
  assert.match(once, /identifier = "\.\.\/\.\.\/\.\.\/Products\.storekit"/);
  assert.equal((once.match(/<StoreKitConfigurationFileReference/g) ?? []).length, 1);
  assert.throws(
    () => storeKit.setStoreKitConfigurationReference('<Scheme/>', 'x'),
    /no LaunchAction/,
  );
});

test('iOS mod selects the app file in the shared scheme without copying it', async () => {
  const projectRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'lokal-storekit-app-'));
  try {
    const platformProjectRoot = path.join(projectRoot, 'ios');
    const schemeDir = path.join(platformProjectRoot, 'App.xcodeproj', 'xcshareddata', 'xcschemes');
    fs.mkdirSync(schemeDir, { recursive: true });
    fs.writeFileSync(path.join(schemeDir, 'App.xcscheme'), SCHEME);
    fs.writeFileSync(path.join(projectRoot, 'Products.storekit'), '{}');

    const config = storeKit.withStoreKitConfiguration(
      { name: 'App', slug: 'app' },
      { path: './Products.storekit' },
    );
    await config.mods.ios.dangerous({
      modRequest: { projectRoot, platformProjectRoot, projectName: 'App', platform: 'ios' },
      modResults: {},
    });

    const scheme = fs.readFileSync(path.join(schemeDir, 'App.xcscheme'), 'utf8');
    const identifier = scheme.match(/identifier = "([^"]+\.storekit)"/)[1];
    assert.equal(identifier, '../../../../Products.storekit');
    // The reference must resolve to the app's real file from the scheme's folder.
    assert.ok(fs.existsSync(path.resolve(schemeDir, identifier)));
    assert.deepEqual(fs.readdirSync(platformProjectRoot), ['App.xcodeproj']);

    fs.rmSync(path.join(projectRoot, 'Products.storekit'));
    await assert.rejects(
      config.mods.ios.dangerous({
        modRequest: { projectRoot, platformProjectRoot, projectName: 'App', platform: 'ios' },
        modResults: {},
      }),
      /file not found/,
    );
  } finally {
    fs.rmSync(projectRoot, { recursive: true, force: true });
  }
});

test('StoreKit file is added to the project navigator once, without a target', () => {
  const references = {};
  const added = [];
  const project = {
    hasFile: (filePath) => added.some((entry) => entry.filePath === filePath),
    getFirstProject: () => ({ firstProject: { mainGroup: 'MAIN_GROUP' } }),
    addFile(filePath, group, options) {
      added.push({ filePath, group, options });
      references.FILE_REF = {
        path: `"${filePath}"`,
        fileEncoding: 4,
        explicitFileType: undefined,
        lastKnownFileType: options.lastKnownFileType,
        includeInIndex: 0,
      };
      return { fileRef: 'FILE_REF' };
    },
    pbxFileReferenceSection: () => references,
    // A target membership would go through these; the plugin must not call them.
    addToPbxBuildFileSection: () => assert.fail('must not create a build file'),
    addToPbxResourcesBuildPhase: () => assert.fail('must not join a target'),
  };

  storeKit.addStoreKitFileReference(project, '../Products.storekit');
  storeKit.addStoreKitFileReference(project, '../Products.storekit');

  assert.deepEqual(added, [
    { filePath: '../Products.storekit', group: 'MAIN_GROUP', options: { lastKnownFileType: 'text' } },
  ]);
  assert.deepEqual(references.FILE_REF, {
    path: '"../Products.storekit"',
    lastKnownFileType: 'text',
    includeInIndex: 1,
  });
});

test('removing storeKitConfiguration clears the scheme selection without --clean', async () => {
  const projectRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'lokal-storekit-off-'));
  try {
    const platformProjectRoot = path.join(projectRoot, 'ios');
    const schemeDir = path.join(platformProjectRoot, 'App.xcodeproj', 'xcshareddata', 'xcschemes');
    const schemeFile = path.join(schemeDir, 'App.xcscheme');
    fs.mkdirSync(schemeDir, { recursive: true });
    fs.writeFileSync(schemeFile, SCHEME);

    const config = storeKit.withoutStoreKitConfiguration({ name: 'App', slug: 'app' });
    const modRequest = { projectRoot, platformProjectRoot, projectName: 'App', platform: 'ios' };
    await config.mods.ios.dangerous({ modRequest, modResults: {} });

    const cleared = fs.readFileSync(schemeFile, 'utf8');
    assert.doesNotMatch(cleared, /StoreKitConfigurationFileReference/);
    assert.match(cleared, /<LaunchAction>\n   <\/LaunchAction>/);
    assert.equal(storeKit.removeStoreKitConfigurationReference(cleared), cleared);

    await assert.rejects(
      config.mods.ios.dangerous({
        modRequest: { projectRoot, platformProjectRoot, platform: 'ios' },
        modResults: {},
      }),
      /did not provide the generated iOS project name/,
    );
  } finally {
    fs.rmSync(projectRoot, { recursive: true, force: true });
  }
});
