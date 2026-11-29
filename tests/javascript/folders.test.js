const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

function coverHarness(rows = []) {
  const source = fs.readFileSync(path.join(__dirname, '../../modules/library/folders.js'), 'utf8');
  const renders = [];
  const frames = [];
  const observers = [];
  const sidebar = () => ({ isConnected: true, querySelectorAll: () => rows });
  let root = sidebar();
  let fail = false;
  const context = {
    document: {
      body: {}, head: { append() {} },
      getElementById: (id) => id === 'Desktop_LeftSidebar_Id' ? root : null,
      createElement(tag) {
        if (tag === 'img') return {
          nodeType: 1, dataset: {}, addEventListener() {},
          matches: (selector) => selector === '[data-jsh-folder-cover]',
          remove() { this.parentElement.image = null; this.parentElement = null; },
        };
        if (tag !== 'canvas') return {};
        return {
          getContext: () => fail ? null : {
            fillRect() {}, fillText(mark) { renders.push(mark); },
          },
          toDataURL: () => 'data:image/png;base64,' + Buffer.from(`${renders.at(-1)}:${renders.length}`).toString('base64'),
        };
      },
    },
    MutationObserver: class {
      constructor(callback) { observers.push(this); this.callback = callback; }
      observe(target) { this.target = target; }
      disconnect() { this.target = null; }
    },
    requestAnimationFrame: (callback) => frames.push(callback),
  };
  const api = vm.runInNewContext(source.replace(/\}\)\(\);\s*$/, 'return { folderMark, folderCover }; })();'), context);
  return {
    ...api, renders, frames, failRendering() { fail = true; },
    flush() { for (const callback of frames.splice(0)) callback(); },
    mutate(records) { observers.find(({ target }) => target === root)?.callback(records); },
    remount() {
      root.isConnected = false;
      root = sidebar();
      observers.find(({ target }) => target === context.document.body)?.callback();
    },
  };
}

test('folder marks preserve leading zeroes and recognize separators', () => {
  const { folderMark } = coverHarness();
  assert.equal(folderMark('00 CORE'), '00');
  assert.equal(folderMark('  07 — Archive'), '07');
  assert.equal(folderMark('2024'), '2024');
  assert.equal(folderMark('٠٠ CORE'), '٠٠');
  assert.equal(folderMark('10cc Live'), 'CL');
});

test('unnumbered folders use initials and empty names keep the native icon', () => {
  const { folderMark } = coverHarness();
  assert.equal(folderMark('Deep Cuts'), 'DC');
  assert.equal(folderMark('Éxitos Jueves'), 'ÉJ');
  assert.equal(folderMark(''), null);
  assert.equal(folderMark('  '), null);
  assert.equal(folderMark(null), null);
});

test('folder covers reuse artwork, refresh on rename and fall back when rendering fails', () => {
  const { folderCover, renders, failRendering } = coverHarness();
  const uri = 'spotify:folder:core';
  const cover = folderCover(uri, '00 CORE');
  assert.match(cover, /^data:image\/png;base64,/);
  assert.equal(folderCover(uri, '00 CORE'), cover);
  assert.notEqual(folderCover(uri, '09 CORE'), cover);
  assert.deepEqual(renders, ['00', '09']);

  failRendering();
  assert.equal(folderCover('spotify:folder:archive', '07 Archive'), null);
});

function libraryRow({ type = 'folder', uri = 'spotify:user:test:folder:core', name = '00 CORE', layout = 'list' } = {}) {
  const slot = { image: null, prepend(image) { this.image = image; image.parentElement = this; } };
  const row = {
    slot,
    __reactFiber$test: { memoizedProps: { libraryItem: { type, uri, name } } },
    title: layout === 'grid' || layout === 'missing' ? null : {
      get id() { return `listrow-title-${row.currentUri}`; },
      textContent: name,
      prepend: slot.prepend,
      image: null,
    },
    currentUri: uri,
    querySelector(selector) {
      if (selector === '[data-jsh-folder-cover]') return slot.image || this.title?.image;
      if (selector === '[id^="listrow-title-"]') return this.title;
      if (selector === '[aria-labelledby^="card-title-"]') {
        return layout === 'grid' ? { getAttribute: () => `card-title-${this.currentUri}` } : null;
      }
      const artworkClass = { list: '.s43kB39VgV0AXSUtdg8K', grid: '.main-card-imagePlaceholder' }[layout];
      return selector.split(', ').includes(artworkClass) ? slot : null;
    },
  };
  return row;
}

test('folder artwork uses the list, compact and grid slots without decorating playlist rows', () => {
  const list = libraryRow();
  const grid = libraryRow({ name: '07 Archive', uri: 'spotify:user:test:folder:nested', layout: 'grid' });
  const compact = libraryRow({ layout: 'compact' });
  const playlist = libraryRow({ type: 'playlist', uri: 'spotify:playlist:nearby' });
  const missing = libraryRow({ layout: 'missing' });
  const h = coverHarness([list, playlist, grid, compact, missing]);
  h.flush();

  assert.equal(list.slot.image?.alt, '');
  assert.equal(list.slot.image?.dataset.jshFolderCover, 'artwork');
  assert.equal(grid.slot.image?.dataset.jshFolderCover, 'artwork');
  assert.equal(compact.title.image?.dataset.jshFolderCover, 'compact');
  assert.equal(playlist.slot.image, null);
  assert.equal(missing.slot.image, null);
  assert.deepEqual(h.renders, ['00', '07']);
});

test('row reuse, rename and library remount keep at most one cover on the matching folder', () => {
  const row = libraryRow();
  const h = coverHarness([row]);
  h.flush();
  const original = row.slot.image;
  assert.ok(original);

  h.mutate([{ type: 'childList', addedNodes: [original], removedNodes: [] }]);
  assert.equal(h.frames.length, 0);
  row.title.textContent = '09 CORE';
  h.mutate([{ type: 'characterData' }]);
  h.mutate([{ type: 'attributes' }]);
  assert.equal(h.frames.length, 1);
  h.flush();
  assert.equal(row.slot.image, original);
  assert.deepEqual(h.renders, ['00', '09']);

  row.currentUri = 'spotify:user:test:folder:other';
  row.title.textContent = '07 Archive';
  row.__reactFiber$test.alternate = { memoizedProps: {
    libraryItem: { type: 'folder', uri: row.currentUri, name: '07 Archive' },
  } };
  h.remount();
  h.flush();
  assert.deepEqual(h.renders, ['00', '09', '07']);

  row.currentUri = 'spotify:playlist:recycled';
  h.mutate([{ type: 'attributes' }]);
  h.flush();
  assert.equal(row.slot.image, null);

  delete row.__reactFiber$test;
  h.mutate([{ type: 'attributes' }]);
  h.flush();
  assert.equal(row.slot.image, null);
});

test('titleless grid rows use the folder name from the committed React tree after rename', () => {
  const row = libraryRow({ layout: 'grid' });
  const fiber = row.__reactFiber$test;
  const root = { stateNode: { current: null }, alternate: {} };
  root.stateNode.current = root;
  fiber.return = root;
  fiber.alternate = { return: root.alternate, memoizedProps: {
    libraryItem: { ...fiber.memoizedProps.libraryItem, name: '09 CORE' },
  } };
  const h = coverHarness([row]);
  h.flush();
  assert.deepEqual(h.renders, ['00']);

  root.stateNode.current = root.alternate;
  h.mutate([{ type: 'attributes' }]);
  h.flush();
  assert.deepEqual(h.renders, ['00', '09']);
});
