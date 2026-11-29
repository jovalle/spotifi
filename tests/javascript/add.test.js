const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', '..', 'modules', 'library', 'add.js'), 'utf8');

test('playlist overlay backgrounds survive missing Spicetify theme variables', () => {
  assert.match(
    source,
    /--adder-surface: var\(--background-elevated-base, var\(--spice-main, #282828\)\)/,
  );
  assert.match(source, /\.panel \{ background-color: var\(--adder-surface\)/);
  assert.match(source, /\.item-card \{[^}]*background-color: var\(--adder-fill\)/);
});

test('playlist search ranks literal title matches first and resets the viewport', () => {
  const helpers = source.slice(source.indexOf('  function normalize('), source.indexOf('  function isTrack('));
  const filter = source.slice(source.indexOf('    function filterPlaylists('), source.indexOf('    async function refreshPlaylists('));
  const longTitle = 'Classics '.repeat(18) + 'JÁY';
  const list = { scrollTop: 320 };
  const context = {
    allPlaylists: ['Jazz and Yesterday', longTitle, 'Jay Z', 'Jay', 'Jazz Tonight'].map((name) => ({ name, saved: false })),
    input: { value: 'jay' },
    list,
    live: {},
    render() {},
    RESULT_LIMIT: 20,
  };
  const result = vm.runInNewContext(helpers + filter + `
    let visiblePlaylists;
    let selectedIndex = 9;
    filterPlaylists();
    ({ names: visiblePlaylists.map(({ name }) => name), selectedIndex });
  `, context);
  assert.deepEqual(Array.from(result.names), ['Jay', 'Jay Z', longTitle, 'Jazz and Yesterday']);
  assert.equal(result.selectedIndex, 0);
  assert.equal(list.scrollTop, 0);
});

test('native curation button keeps Spotify click and tooltip behavior', () => {
  const listeners = {};
  const shortcuts = [];
  class Element {
    closest(selector) {
      return selector === 'button[aria-checked]' ? this : null;
    }
  }
  const button = new Element();
  button.isConnected = true;
  button.getAttribute = () => null;
  button.__reactFiber$test = {
    memoizedProps: {
      curateDefault() {},
      uri: 'spotify:track:test',
    },
  };
  button.setAttribute = (name, value) => {
    if (name === 'aria-label') button.ariaLabel = value;
  };
  const Spicetify = {
    ContextMenu: {},
    Keyboard: { registerShortcut: (shortcut) => shortcuts.push(shortcut) },
    Player: {},
  };
  vm.runInNewContext(source, {
    document: {
      addEventListener() {},
      body: {},
      createElement: () => ({}),
      getElementById: () => null,
      head: { append() {} },
      querySelectorAll: () => [button],
    },
    Element,
    MutationObserver: class {
      observe() {}
    },
    navigator: { userAgentData: { platform: 'macOS' }, platform: 'MacIntel' },
    requestAnimationFrame: (callback) => callback(),
    Spicetify,
    window: {
      Spicetify,
      addEventListener: (type, handler) => {
        listeners[type] = handler;
      },
    },
  });

  assert.equal(listeners.click, undefined);
  assert.equal(button.ariaLabel, undefined);
  assert.equal(shortcuts[0].meta, true);
});

function addHarness(buttons = [], options = {}) {
  const Platform = { LocalStorageAPI: { namespace: 'first-account' }, ...options.Platform };
  const observers = [];
  const playerEvents = {};
  let scanCount = 0;
  const Spicetify = {
    Platform,
    Player: { data: { item: { uri: 'spotify:track:first' } },
      origin: { _events: { addListener: (name, callback) => { playerEvents[`origin-${name}`] = callback; } } },
      addEventListener: (name, callback) => { playerEvents[name] = callback; } },
    ContextMenu: {},
    Keyboard: { registerShortcut() {} },
    showNotification() {},
  };
  const window = { Spicetify, addEventListener() {} };
  vm.runInNewContext(source, {
    window,
    Spicetify,
    document: {
      addEventListener() {},
      createElement: () => ({}),
      head: { append() {} },
      body: {},
      querySelectorAll: () => { scanCount += 1; return buttons; },
    },
    navigator: { platform: 'MacIntel' },
    MutationObserver: class {
      constructor(callback) { observers.push(callback); }
      observe() {}
    },
    requestAnimationFrame: (callback) => callback(),
    Date: options.Date || Date,
    setTimeout: () => 0,
  });
  return { api: window.JshMusic.add, window, Platform, Spicetify,
    mutate: (records) => observers[0](records), scans: () => scanCount,
    songchange: () => playerEvents.songchange(), update: () => playerEvents['origin-update']() };
}

test('Add state excludes Liked/Loved Songs, fails closed, and follows account and track changes', async () => {
  const h = addHarness();
  h.window.JshMusic.love = { playlistUri: async () => 'spotify:playlist:loved' };
  let rows = [
    { uri: 'spotify:playlist:37i9dQZF1F5p3rmiWPIYgZ', name: 'Titres likés', hasCuratedItems: true },
    { uri: 'spotify:playlist:loved', name: 'Loved Songs', hasCuratedItems: true },
    { uri: 'spotify:playlist:other', name: 'Other', hasCuratedItems: false },
  ];
  h.Platform.CurationAPI = {
    curateItems() {},
    getCurationContexts: async () => ({ items: structuredClone(rows) }),
  };
  const state = async (uri = 'spotify:track:first') => {
    h.api.state(uri);
    await new Promise(setImmediate);
    return h.api.state(uri);
  };
  assert.equal(h.api.state('spotify:track:first'), undefined);
  assert.equal(await state(), false);
  rows[2].hasCuratedItems = true;
  assert.equal(await state('spotify:track:other'), true);
  h.Platform.LocalStorageAPI.namespace = 'second-account';
  rows[2].hasCuratedItems = false;
  assert.equal(h.api.state('spotify:track:other'), undefined);
  assert.equal(await state('spotify:track:other'), false);
  rows[2].hasCuratedItems = undefined;
  assert.equal(await state('spotify:track:unknown'), undefined);
  h.Platform.CurationAPI.getCurationContexts = async () => { throw new Error('offline'); };
  assert.equal(await state('spotify:track:offline'), undefined);
});

test('membership follows capped pages and counts ordinary playlists with reserved names', async () => {
  const h = addHarness();
  h.window.JshMusic.love = { playlistUri: async () => 'spotify:playlist:loved' };
  const rows = [
    { uri: 'spotify:playlist:37i9dQZF1F5p3rmiWPIYgZ', name: 'Liked Songs', hasCuratedItems: true },
    { uri: 'spotify:playlist:loved', name: 'Loved Songs', hasCuratedItems: true },
    { uri: 'spotify:playlist:other', name: 'Liked Songs', hasCuratedItems: true },
  ];
  const offsets = [];
  h.Platform.CurationAPI = {
    curateItems() {},
    getCurationContexts: async ({ offset }) => {
      offsets.push(offset);
      return { items: rows.slice(offset, offset + 1), totalLength: rows.length };
    },
  };
  assert.equal(h.api.state('spotify:track:first'), undefined);
  await new Promise(setImmediate);
  assert.equal(h.api.state('spotify:track:first'), true);
  assert.deepEqual(offsets, [0, 1, 2]);
});

function removalHarness(options = {}) {
  const h = addHarness([], options);
  const uri = 'spotify:track:first';
  let rows = [
    { uri: 'spotify:track:before', uid: 'before' },
    { uri, uid: 'playing' },
    { uri, uid: 'duplicate' },
    { uri: 'spotify:track:after', uid: 'after' },
  ];
  let sequence = 0;
  const data = h.Spicetify.Player.data;
  data.context = { uri: 'spotify:playlist:one' };
  data.item = { uri, uid: 'playing', provider: 'context' };
  const mutations = [];
  h.Platform.PlaylistAPI = {
    getMetadata: async () => ({ canAdd: true, canRemove: true, name: 'First playlist' }),
    getContents: async (_, { offset, limit }) => ({
      items: rows.slice(offset, offset + limit),
      totalLength: rows.length,
    }),
    remove: async (context, items) => {
      mutations.push({ action: 'remove', context, items: JSON.parse(JSON.stringify(items)) });
      rows = rows.filter((row) => !items.some((item) => item.uid === row.uid));
    },
    add: async (context, items, position) => {
      mutations.push({ action: 'add', context, items, position });
      const anchor = position.before || position.after;
      const index =
        anchor === 'start'
          ? 0
          : anchor === 'end'
            ? rows.length
            : rows.findIndex((row) => row.uid === anchor.uid) + (position.after ? 1 : 0);
      rows.splice(index, 0, { uri: items[0], uid: `restored-${++sequence}` });
    },
  };
  return {
    ...h,
    data,
    mutations,
    get rows() {
      return rows;
    },
    set rows(value) {
      rows = value;
    },
    async selection() {
      h.api.removalState();
      await new Promise(setImmediate);
      return h.api.removalState();
    },
    change: (action, state = h.api.removalState()) => h.api.changePlayingPlaylist(action, state),
  };
}

test('deferred removal is reversible until playback changes and removes only the captured occurrence', async () => {
  const h = removalHarness();
  await h.selection();
  assert.equal(h.api.deferredState().mode, 'remove');
  h.api.toggleDeferred();
  assert.equal(h.api.deferredState().selected, true);
  h.songchange();
  assert.equal(h.mutations.length, 0);
  h.api.toggleDeferred();
  h.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
  h.songchange();
  await new Promise(setImmediate);
  assert.equal(h.mutations.length, 0);
  h.data.item = { uri: 'spotify:track:first', uid: 'playing', provider: 'context' };
  h.songchange();
  h.api.toggleDeferred();
  h.data.context.uri = 'spotify:playlist:other';
  h.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
  h.songchange();
  h.songchange();
  await new Promise(setImmediate);
  assert.equal(h.mutations.length, 1);
  assert.equal(h.mutations[0].context, 'spotify:playlist:one');
  assert.equal(h.mutations[0].items[0].uid, 'playing');
  assert.ok(h.rows.some((row) => row.uid === 'duplicate'));
});

test('deferred hide is limited to eligible personalized contexts and captures the original playlist', async () => {
  const h = removalHarness();
  const calls = [];
  h.Platform.PlaylistAPI.getMetadata = async () => ({ canRemove: false, name: 'Made for you' });
  const feedback = { getCapabilities: () => ({ canBan: true }),
    addContextTrackBan: async (...args) => calls.push(args) };
  h.Platform.Registry = { resolve: (key) => key === Symbol.for('FeedbackAPI') ? feedback : null };
  h.data.context.metadata = { format_list_type: 'artistsets' };
  await h.selection();
  assert.equal(h.api.deferredState().mode, 'hide');
  h.api.toggleDeferred();
  assert.equal(calls.length, 0);
  h.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
  h.songchange();
  await new Promise(setImmediate);
  assert.deepEqual(calls, [['spotify:playlist:one', 'spotify:track:first', 'context']]);
  h.data.context.metadata.format_list_type = 'ordinary';
  assert.equal(h.api.deferredState().mode, null);
});

test('deferred removal fails closed on account or permission changes', async () => {
  const accountChange = removalHarness();
  await accountChange.selection();
  accountChange.api.toggleDeferred();
  accountChange.Platform.LocalStorageAPI.namespace = 'other';
  accountChange.songchange();
  await new Promise(setImmediate);
  assert.equal(accountChange.mutations.length, 0);
  const permissionChange = removalHarness();
  await permissionChange.selection();
  permissionChange.api.toggleDeferred();
  permissionChange.Platform.PlaylistAPI.getMetadata = async () => ({ canRemove: false });
  permissionChange.data.item.uid = 'next';
  permissionChange.songchange();
  await new Promise(setImmediate);
  assert.equal(permissionChange.mutations.length, 0);
});

test('deferred removal finds an unambiguous playlist entry when Spotify omits its UID', async () => {
  const h = removalHarness();
  h.rows = h.rows.filter((row) => row.uid !== 'duplicate');
  h.data.item.uid = '';
  await h.selection();
  h.api.deferredState();
  await new Promise(setImmediate);
  assert.equal(h.api.deferredState().mode, 'remove');
  h.api.toggleDeferred();
  h.data.item.uid = 'playing';
  h.update();
  await new Promise(setImmediate);
  assert.equal(h.api.deferredState().selected, true);
  assert.equal(h.mutations.length, 0);
  h.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
  h.update();
  await new Promise(setImmediate);
  assert.equal(h.mutations[0].items[0].uid, 'playing');
});

test('deferred removal does not guess between duplicate playlist entries when UID is missing', async () => {
  const h = removalHarness();
  h.data.item.uid = '';
  await h.selection();
  h.api.deferredState();
  await new Promise(setImmediate);
  assert.equal(h.api.deferredState().mode, null);
  h.data.item.uid = 'playing';
  h.update();
  await new Promise(setImmediate);
  assert.equal(h.api.deferredState().mode, 'remove');
});

test('queued entries resolve playlist UIDs without guessing between duplicates', async () => {
  const h = removalHarness();
  h.data.item.provider = 'queue';
  await h.selection();
  h.api.deferredState();
  await new Promise(setImmediate);
  assert.equal(h.api.deferredState().mode, 'remove');
  h.api.toggleDeferred();
  h.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
  h.songchange();
  await new Promise(setImmediate);
  assert.equal(h.mutations[0].items[0].uid, 'playing');
  const other = removalHarness();
  other.data.item.provider = 'queue';
  other.data.item.uid = 'queue-only-uid';
  await other.selection();
  other.api.deferredState();
  await new Promise(setImmediate);
  assert.equal(other.api.deferredState().mode, null);
  for (const queueUid of ['queue-only-uid', '']) {
    const unique = removalHarness();
    unique.rows = unique.rows.filter((row) => row.uid !== 'duplicate');
    unique.data.item.provider = 'queue';
    unique.data.item.uid = queueUid;
    await unique.selection();
    unique.api.deferredState();
    await new Promise(setImmediate);
    assert.equal(unique.api.deferredState().mode, 'remove');
    unique.api.toggleDeferred();
    unique.data.item = { uri: 'spotify:track:next', uid: 'next', provider: 'context' };
    unique.songchange();
    await new Promise(setImmediate);
    assert.equal(unique.mutations[0].items[0].uid, 'playing');
  }
});

test('Remove deletes the playing duplicate only; Undo restores its position and repeated Remove uses the new UID', async () => {
  const h = removalHarness();
  assert.equal((await h.selection()).enabled, true);
  assert.equal((await h.change('remove')).ok, true);
  assert.deepEqual(
    h.rows.map((row) => row.uid),
    ['before', 'duplicate', 'after'],
  );
  assert.equal(h.api.removalState().action, 'undo');
  assert.equal((await h.change('undo')).ok, true);
  assert.deepEqual(
    h.rows.map((row) => row.uid),
    ['before', 'restored-1', 'duplicate', 'after'],
  );
  assert.equal((await h.change('remove')).ok, true);
  assert.equal(h.mutations[2].items[0].uid, 'restored-1');
});

test('Undo survives pause; expires on occurrence, context, provider, track or account transition', async () => {
  for (const change of [
    (h) => {
      h.data.item.uid = 'duplicate';
    },
    (h) => {
      h.data.context.uri = 'spotify:playlist:other';
    },
    (h) => {
      h.data.item.provider = 'queue';
    },
    (h) => {
      h.data.item.uri = 'spotify:track:other';
    },
    (h) => {
      h.Platform.LocalStorageAPI.namespace = 'other-account';
    },
  ]) {
    const h = removalHarness();
    await h.selection();
    await h.change('remove');
    h.data.isPaused = true;
    assert.equal(h.api.removalState().action, 'undo');
    change(h);
    assert.equal(h.api.removalState().action, 'remove');
    h.data.item.uid = 'playing';
    assert.equal(h.api.removalState().action, 'remove');
  }
});

test('Remove fails closed for non-playlist, queued, missing UID, unknown permissions and changed selection', async () => {
  for (const change of [
    (h) => {
      h.data.context.uri = 'spotify:album:one';
    },
    (h) => {
      h.data.item.provider = 'queue';
    },
    (h) => {
      h.data.item.provider = 'autoplay';
    },
    (h) => {
      h.data.item.uid = '';
    },
    (h) => {
      h.Platform.PlaylistAPI.getMetadata = async () => ({ canAdd: true });
    },
    (h) => {
      h.Platform.PlaylistAPI.getMetadata = async () => ({ canRemove: true });
    },
  ]) {
    const h = removalHarness();
    change(h);
    assert.equal((await h.selection()).enabled, false);
    assert.equal((await h.change('remove')).ok, false);
    assert.equal(h.mutations.length, 0);
  }
  const h = removalHarness();
  const expected = await h.selection();
  h.Platform.PlaylistAPI.getMetadata = async () => {
    h.data.item.uid = 'duplicate';
    return { canAdd: true, canRemove: true };
  };
  assert.equal((await h.change('remove', expected)).ok, false);
  assert.equal(h.mutations.length, 0);
});

test('Remove serializes repeats, and an intercepted mutation never reports success', async () => {
  const h = removalHarness();
  const expected = await h.selection();
  let release;
  h.Platform.PlaylistAPI.remove = () =>
    new Promise((resolve) => {
      release = resolve;
    });
  const pending = h.change('remove', expected);
  await new Promise(setImmediate);
  assert.equal((await h.change('remove', expected)).ok, false);
  release();
  assert.equal((await pending).ok, false);
  assert.equal(h.api.removalState().action, 'remove');
});

test('Undo verifies uncertain writes and external restores without duplicating membership', async () => {
  const h = removalHarness();
  await h.selection();
  const remove = h.Platform.PlaylistAPI.remove;
  h.Platform.PlaylistAPI.remove = async (...args) => {
    await remove(...args);
    throw new Error('Lost response');
  };
  assert.equal((await h.change('remove')).ok, false);
  assert.equal(h.api.removalState().action, 'undo');
  const add = h.Platform.PlaylistAPI.add;
  h.Platform.PlaylistAPI.add = async (...args) => {
    await add(...args);
    throw new Error('Lost add response');
  };
  assert.equal((await h.change('undo')).ok, false);
  assert.equal((await h.change('undo')).ok, true);
  assert.equal(h.mutations.filter((m) => m.action === 'add').length, 1);
  assert.equal(h.api.removalState().action, 'remove');

  const external = removalHarness();
  await external.selection();
  await external.change('remove');
  external.rows.splice(1, 0, { uri: external.data.item.uri, uid: 'external-restore' });
  assert.equal((await external.change('undo')).ok, true);
  assert.equal(external.mutations.length, 1);
});

test('Undo checks fresh permissions and rejects reversed or lost placement anchors', async () => {
  for (const alter of [
    (h) => {
      h.rows.reverse();
    },
    (h) => {
      h.rows = [];
    },
    (h) => {
      h.Platform.PlaylistAPI.getMetadata = async () => ({ canRemove: true });
    },
  ]) {
    const h = removalHarness();
    await h.selection();
    await h.change('remove');
    alter(h);
    assert.equal((await h.change('undo')).ok, false);
    assert.equal(h.mutations.length, 1);
    assert.equal(h.api.removalState().action, 'undo');
  }
});

test('Undo restores boundary and sole entries; Remove reads natural order through multiple pages', async () => {
  for (const index of [0, 1, 2]) {
    const h = removalHarness();
    h.rows = [
      { uri: 'spotify:track:x', uid: 'x' },
      { uri: 'spotify:track:y', uid: 'y' },
    ];
    h.rows.splice(index, 0, { uri: h.data.item.uri, uid: 'playing' });
    await h.selection();
    await h.change('remove');
    assert.equal((await h.change('undo')).ok, true);
    assert.equal(h.rows[index].uid, 'restored-1');
  }
  const sole = removalHarness();
  sole.rows = [{ uri: sole.data.item.uri, uid: 'playing' }];
  await sole.selection();
  await sole.change('remove');
  assert.equal((await sole.change('undo')).ok, true);

  const paged = removalHarness();
  paged.rows = Array.from({ length: 205 }, (_, i) => ({ uri: 'spotify:track:other', uid: `${i}` }));
  paged.rows[150] = { uri: paged.data.item.uri, uid: 'playing' };
  await paged.selection();
  await paged.change('remove');
  assert.equal((await paged.change('undo')).ok, true);
  assert.equal(paged.rows[150].uid, 'restored-1');
});

test('Undo refuses external or uncertain matching entries at the wrong position', async () => {
  for (const lostResponse of [false, true]) {
    const h = removalHarness();
    await h.selection();
    await h.change('remove');
    if (lostResponse) {
      h.Platform.PlaylistAPI.add = async () => {
        h.rows.push({ uri: h.data.item.uri, uid: 'wrong-slot' });
        throw new Error('Lost response');
      };
      assert.equal((await h.change('undo')).ok, false);
    } else h.rows.push({ uri: h.data.item.uri, uid: 'external-wrong-slot' });
    assert.equal((await h.change('undo')).ok, false);
    assert.equal(h.api.removalState().action, 'undo');
    assert.equal(h.rows.filter((row) => row.uri === h.data.item.uri).length, 2);
  }
});

test('Undo rejects a resolved add at the wrong position and cannot remove an unrelated external restore', async () => {
  const h = removalHarness();
  await h.selection();
  await h.change('remove');
  h.Platform.PlaylistAPI.add = async () => {
    h.rows.push({ uri: h.data.item.uri, uid: 'wrong-slot' });
  };
  assert.equal((await h.change('undo')).ok, false);
  assert.equal(h.api.removalState().action, 'undo');
  const external = removalHarness();
  await external.selection();
  await external.change('remove');
  external.rows.splice(1, 0, { uri: external.data.item.uri, uid: 'external-restore' });
  assert.equal((await external.change('undo')).ok, true);
  assert.equal((await external.change('remove')).ok, false);
  assert.equal(external.mutations.length, 1);
});

test('idle Remove state caches permissions, and a write still checks fresh permissions', async () => {
  let now = 100000;
  const h = removalHarness({ Date: class extends Date { static now() { return now; } } });
  let reads = 0;
  h.Platform.PlaylistAPI.getMetadata = async () => {
    reads += 1;
    return { canAdd: true, canRemove: true, name: 'First playlist' };
  };
  await h.selection();
  for (let i = 0; i < 20; i++) {
    now += 60000;
    assert.equal(h.api.removalState().enabled, true);
  }
  assert.equal(reads, 1);
  h.Platform.PlaylistAPI.getMetadata = async () => ({ canAdd: false, canRemove: false });
  assert.equal((await h.change('remove')).ok, false);
  assert.deepEqual(h.mutations, [], 'cached UI permissions never authorize a playlist write');
});

function selectorHarness(items = [], options = {}) {
  const h = addHarness([], options);
  const reads = [];
  const writes = [];
  let rows = items;
  h.Platform.LibraryAPI = {
    getContents: async (options) => {
      assert.deepEqual(Array.from(options.filters), ['2', '101']);
      assert.equal(options.sortOrder, '5');
      assert.equal(options.flattenTree, true);
      return { items: structuredClone(rows.slice(options.offset, options.offset + options.limit)), totalLength: rows.length };
    },
  };
  h.Platform.CurationAPI = {
    async getCurationContexts(options) {
      reads.push(options);
      return { items: structuredClone(rows.slice(options.offset, options.offset + options.limit)), totalLength: rows.length };
    },
    async curateItems(uri, add, remove) {
      writes.push({ uri, add, remove });
      for (const item of rows) {
        if (add.includes(item.uri)) item.hasCuratedItems = true;
        if (remove.includes(item.uri)) item.hasCuratedItems = false;
      }
    },
  };
  return { ...h, reads, writes, rows: (next) => { rows = next; },
    async load() { h.api.playlistSelection(); await new Promise(setImmediate); return h.api.playlistSelection(); } };
}
const playlistItem = (id, saved = false) => ({ uri: `spotify:playlist:${id}`, name: id, hasCuratedItems: saved });

test('confirmed membership and playlist lists stay cached while idle, and change events refresh without clearing the checkmark', async () => {
  let now = 100000;
  let changed;
  const h = selectorHarness([playlistItem('other', true)], {
    Date: class extends Date { static now() { return now; } },
    Platform: { LibraryAPI: { getEvents: () => ({ addListener: (type, callback) => { if (type === 'operation_complete') changed = callback; } }) } },
  });
  const uri = 'spotify:track:first';
  h.api.state(uri);
  await h.load();
  assert.equal(h.api.state(uri), true);
  const reads = h.reads.length;
  const scans = h.scans();
  for (let i = 0; i < 20; i++) {
    now += 60000;
    assert.equal(h.api.state(uri), true);
    assert.equal(h.api.playlistSelection().loading, false);
  }
  h.mutate([{ type: 'childList', target: {}, addedNodes: [{ nodeType: 3 }], removedNodes: [] }]);
  assert.equal(h.scans(), scans, 'unrelated DOM changes do not rescan curation buttons');
  assert.equal(h.reads.length, reads, 'idle companion reads do not reload Spotify playlists');

  h.rows([playlistItem('other', false)]);
  changed();
  assert.equal(h.api.state(uri), true, 'confirmed membership survives the pending refresh');
  await h.load();
  assert.equal(h.api.state(uri), false);
  assert.equal(h.api.playlistSelection().playlists[0].saved, false);
  assert.ok(h.reads.length > reads);

  h.Platform.CurationAPI.getCurationContexts = async () => { throw new Error('offline'); };
  changed();
  assert.equal(h.api.state(uri), false);
  await new Promise(setImmediate);
  assert.equal(h.api.state(uri), false, 'a failed refresh retains the confirmed checkmark');
  h.Platform.CurationAPI.getCurationContexts = async () => ({ items: [playlistItem('other', true)] });
  now += 10001;
  assert.equal(h.api.state(uri), false);
  await new Promise(setImmediate);
  assert.equal(h.api.state(uri), true, 'failed reads can retry and recover');
});

test('dial membership comes first, keeps native recent-edit order and caches reads', async () => {
  const h = selectorHarness([playlistItem('recent'), playlistItem('inRecent', true), playlistItem('old'), playlistItem('inOld', true)]);
  const state = await h.load();
  assert.equal(state.ready, true);
  assert.deepEqual(Array.from(state.playlists, (p) => p.name), ['inRecent', 'inOld', 'recent', 'old']);
  for (let i = 0; i < 100; i++) h.api.playlistSelection();
  assert.equal(h.reads.length, 1);
  assert.equal(h.reads[0].sortOrder, 5);
  assert.deepEqual(Array.from(state.playlists, (p) => p.recent), [1, 3, 0, 2]);
  h.Spicetify.Player.data.item.uri = 'spotify:track:next';
  assert.equal(h.api.playlistSelection().ready, false);
  await new Promise(setImmediate);
  assert.equal(h.reads.length, 2);
  h.Platform.LocalStorageAPI.namespace = 'other';
  assert.equal(h.api.playlistSelection().ready, false);
});

test('dial paginates playlists, ignores folders, and preserves recency when no playlist contains the track', async () => {
  const rows = Array.from({ length: 1001 }, (_, i) => playlistItem(String(i)));
  rows.splice(3, 0, { uri: 'spotify:folder:one', name: 'Folder' });
  const h = selectorHarness(rows);
  const state = await h.load();
  assert.equal(state.playlists.length, 1001);
  assert.equal(state.playlists[0].uri, 'spotify:playlist:0');
  assert.equal(state.playlists.at(-1).uri, 'spotify:playlist:1000');
  assert.deepEqual(h.reads.map((r) => r.offset), [0, 1000]);
});

test('dial toggles once, confirms membership, rejects stale state and cannot mutate without membership data', async () => {
  const h = selectorHarness([playlistItem('one')]);
  await h.load();
  const expected = { playlist: 'spotify:playlist:one', saved: false };
  const result = await h.api.toggleSelectedPlaylist(expected, () => {});
  assert.equal(result.ok, true);
  assert.deepEqual(h.writes.map((w) => [w.uri, Array.from(w.add), Array.from(w.remove)]),
    [['spotify:track:first', ['spotify:playlist:one'], []]]);
  assert.equal(h.api.playlistSelection().playlists[0].saved, true);
  await assert.rejects(h.api.toggleSelectedPlaylist(expected, () => {}), /membership changed/);
  await h.api.toggleSelectedPlaylist({ ...expected, saved: true }, () => {});
  assert.equal(h.api.playlistSelection().playlists[0].saved, false);
  assert.equal(h.writes.length, 2);
  h.rows([{ uri: expected.playlist, name: 'Unknown' }]);
  await assert.rejects(h.api.toggleSelectedPlaylist(expected, () => {}), /membership changed/);
  assert.equal(h.writes.length, 2);
  const offline = addHarness();
  offline.api.playlistSelection();
  await new Promise(setImmediate);
  assert.equal(offline.api.playlistSelection().ready, false);
  assert.match(offline.api.playlistSelection().error, /unavailable/);
});

test('dial rejects track/account changes during lookup, serializes presses and does not retry lost writes', async () => {
  for (const change of ['track', 'account']) {
    const h = selectorHarness([playlistItem('one')]);
    await h.load();
    const read = h.Platform.CurationAPI.getCurationContexts;
    let release;
    h.Platform.CurationAPI.getCurationContexts = async (options) => {
      await new Promise((resolve) => { release = resolve; });
      return read(options);
    };
    const toggle = h.api.toggleSelectedPlaylist({ playlist: 'spotify:playlist:one', saved: false }, () => {});
    await assert.rejects(h.api.toggleSelectedPlaylist({ playlist: 'spotify:playlist:one', saved: false }, () => {}), /unavailable/);
    if (change === 'track') h.Spicetify.Player.data.item.uri = 'spotify:track:next';
    else h.Platform.LocalStorageAPI.namespace = 'other';
    release();
    await assert.rejects(toggle, /changed/);
    assert.equal(h.writes.length, 0);
  }
  const h = selectorHarness([playlistItem('one')]);
  await h.load();
  let attempts = 0;
  h.Platform.CurationAPI.curateItems = async () => { attempts++; throw new Error('Lost response'); };
  await assert.rejects(h.api.toggleSelectedPlaylist({ playlist: 'spotify:playlist:one', saved: false }, () => {}), /Lost response/);
  assert.equal(attempts, 1);
});

test('dial rejects unconfirmed writes and late refreshes cannot overwrite verified membership', async () => {
  const h = selectorHarness([playlistItem('one')]);
  await h.load();
  let release;
  const read = h.Platform.CurationAPI.getCurationContexts;
  h.Spicetify.Player.data.item.uri = 'spotify:track:next';
  h.Platform.CurationAPI.getCurationContexts = async () => new Promise((resolve) => { release = resolve; });
  h.api.playlistSelection();
  await new Promise(setImmediate);
  h.Platform.CurationAPI.getCurationContexts = read;
  await h.api.toggleSelectedPlaylist({ playlist: 'spotify:playlist:one', saved: false }, () => {});
  release({ items: [playlistItem('one', false)], totalLength: 1 });
  await new Promise(setImmediate);
  assert.equal(h.api.playlistSelection().playlists[0].saved, true);
  h.Platform.CurationAPI.curateItems = async () => {};
  await assert.rejects(h.api.toggleSelectedPlaylist({ playlist: 'spotify:playlist:one', saved: true }, () => {}), /unconfirmed/);
});

test('dial exports cover URLs and global recency independently of membership grouping', async () => {
  const rows = [playlistItem('oldSaved', true), playlistItem('newOut'), playlistItem('newSaved', true)];
  rows[0].images = [{ url: 'spotify:image:cover' }];
  const h = selectorHarness(rows);
  h.Platform.LibraryAPI.getContents = async () => ({ items: [rows[1], rows[2], rows[0]], totalLength: 3 });
  const state = await h.load();
  assert.deepEqual(Array.from(state.playlists, (p) => p.name), ['newSaved', 'oldSaved', 'newOut']);
  const old = state.playlists.find((p) => p.name === 'oldSaved');
  assert.equal(old.recent, 2);
  assert.equal(old.image, 'https://i.scdn.co/image/cover');
});
