const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

function setup() {
  const source = fs.readFileSync(path.join(__dirname, '../../modules/playback/artwork.js'), 'utf8');
  const observers = [];
  const document = {};
  class Element extends EventTarget {
    constructor(tag) {
      super();
      this.tag = tag;
      this.children = [];
      this.style = {};
      this.dataset = {};
      this.attributes = {};
    }
    append(...children) {
      for (const child of children) {
        child.parentElement = this;
        this.children.push(child);
      }
    }
    remove() {
      const parent = this.parentElement;
      if (parent) parent.children.splice(parent.children.indexOf(this), 1);
      this.parentElement = null;
    }
    get isConnected() { return this === document.body || Boolean(this.parentElement?.isConnected); }
    setAttribute(name, value) { this.attributes[name] = value; }
    getAttribute(name) { return this.attributes[name] ?? null; }
    querySelector(tag) { return this.find((element) => element !== this && element.tag === tag); }
    closest(tags) {
      if (tags.split(', ').includes(this.tag)) return this;
      return this.parentElement?.closest(tags);
    }
    focus() { if (!this.hidden) document.activeElement = this; }
    showModal() { this.open = true; }
    close() { this.open = false; }
    getBoundingClientRect() {
      return { left: 10, top: 20, width: this.clientWidth, height: this.clientHeight };
    }
    setPointerCapture(id) { this.captured = id; }
    hasPointerCapture(id) { return this.captured === id; }
    releasePointerCapture() { this.captured = null; }
    emit(type, fields) {
      const event = Object.assign(new Event(type, { cancelable: true }), fields);
      this.dispatchEvent(event);
      return event;
    }
    find(predicate) {
      if (predicate(this)) return this;
      for (const child of this.children) {
        const result = child.find(predicate);
        if (result) return result;
      }
    }
  }
  document.body = new Element('body');
  document.head = new Element('head');
  document.createElement = (tag) => new Element(tag);
  const fallback = new Element('button');
  document.body.append(fallback);
  document.querySelector = () => fallback;
  const covers = [];
  document.querySelectorAll = () => covers.filter((cover) => cover.isConnected);
  const player = { data: {} };
  const context = {
    document,
    window: { Spicetify: { Player: player }, getComputedStyle: () => ({ position: 'static' }) },
    ResizeObserver: class {
      constructor(callback) { this.callback = callback; observers.push(this); }
      observe(target) { this.target = target; }
      disconnect() { this.target = null; }
    },
  };
  const api = vm.runInNewContext(source.replace(/(?:\/\* startup \*\/|start\(\);)\n\}\)\(\);\s*$/,
    'return { openViewer, get syncCoverButtons() { return syncCoverButtons; } };\n})();'), context);
  function view() {
    const dialog = document.body.find((element) => element.tag === 'dialog');
    const image = dialog.find((element) => element.tag === 'img');
    const stage = image.parentElement;
    return {
      dialog, image, stage,
      button: (name) => dialog.find((element) => element.tag === 'button' && element.getAttribute('aria-label') === name),
      status: dialog.find((element) => element.getAttribute('role') === 'status'),
      resize(width, height) {
        stage.clientWidth = width;
        stage.clientHeight = height;
        observers.find(({ target }) => target === stage)?.callback();
      },
      load(width = 640, height = 640) {
        image.naturalWidth = width;
        image.naturalHeight = height;
        image.emit('load');
      },
    };
  }
  function open(sources = ['https://i.scdn.co/image/cover']) {
    const opener = new Element('button');
    document.body.append(opener);
    api.openViewer({ sources, title: 'Album' }, opener);
    return { ...view(), opener };
  }
  function mount(tag, url) {
    const host = new Element('div');
    const native = new Element(tag);
    const image = new Element('img');
    image.src = url;
    native.append(image);
    host.append(native);
    document.body.append(host);
    covers.push(native);
    return {
      host, native, image,
      get expand() { return host.children.find((element) => element.dataset.jshArtworkExpand !== undefined); },
    };
  }
  return {
    document, fallback, open, view, mount,
    track(item) { player.data.item = item; api.syncCoverButtons(); },
  };
}

function wheel(stage, deltaY, clientX = 310, clientY = 195) {
  return stage.emit('wheel', { deltaY, deltaMode: 0, clientX, clientY });
}

test('viewer controls show distinct symbols and keep their accessible names', () => {
  const viewer = setup().open();
  const controls = ['Zoom out', 'Zoom in', 'Reset zoom', 'Close'].map(viewer.button);
  for (const control of controls) {
    assert.equal(control.textContent || '', '');
    assert.match(control.innerHTML, /<svg\b[^>]*aria-hidden="true"/);
  }
  assert.equal(new Set(controls.map((control) => control.innerHTML)).size, controls.length);
});

test('the cover fits, zooms around the pointer, and scales with the window', () => {
  const viewer = setup().open();
  viewer.resize(500, 400);
  viewer.load();
  assert.equal(viewer.image.style.width, '400px');
  assert.equal(viewer.image.style.height, '400px');
  assert.equal(viewer.image.style.transform, 'translate(0px, 0px)');
  assert.equal(wheel(viewer.stage, -240).defaultPrevented, true);
  assert.equal(viewer.image.style.width, '800px');
  assert.equal(viewer.image.style.transform, 'translate(-50px, 25px)');
  viewer.resize(320, 320);
  assert.equal(viewer.image.style.width, '640px');
  assert.equal(viewer.image.style.transform, 'translate(-40px, 20px)');
  viewer.button('Reset zoom').emit('click');
  assert.equal(viewer.image.style.width, '320px');
  assert.equal(viewer.image.style.transform, 'translate(0px, 0px)');
  assert.equal(viewer.button('Zoom out').disabled, true);
  viewer.button('Zoom in').emit('click');
  assert.equal(Number.parseFloat(viewer.image.style.width) > 320, true);
  assert.equal(viewer.image.style.transform, 'translate(0px, 0px)');
  viewer.button('Zoom out').emit('click');
  assert.equal(viewer.image.style.width, '320px');
  viewer.resize(640, 360);
  assert.equal(viewer.image.style.width, '360px');
});

test('panning stays within the image, including after a drag is canceled', () => {
  const viewer = setup().open();
  const stage = viewer.stage;
  viewer.resize(500, 400);
  viewer.load();
  wheel(stage, -240);
  stage.emit('pointerdown', { button: 0, isPrimary: true, pointerId: 3, clientX: 100, clientY: 100 });
  assert.equal(stage.hasPointerCapture(3), true);
  stage.emit('pointermove', { pointerId: 3, clientX: 1020, clientY: 1000 });
  assert.equal(viewer.image.style.transform, 'translate(150px, 200px)');
  stage.emit('pointercancel', { pointerId: 3 });
  assert.equal(stage.hasPointerCapture(3), false);
  stage.emit('pointermove', { pointerId: 3, clientX: 20, clientY: 30 });
  assert.equal(viewer.image.style.transform, 'translate(150px, 200px)');
  wheel(stage, -2000);
  assert.equal(viewer.image.style.width, '1600px');
  wheel(stage, 2000);
  assert.equal(viewer.image.style.width, '400px');
  assert.equal(viewer.image.style.transform, 'translate(0px, 0px)');
  viewer.load(800, 100);
  wheel(stage, -240);
  assert.match(viewer.image.style.transform, /, 0px\)$/);
});

test('failed artwork falls back once and the viewer stays closable', () => {
  const fixture = setup();
  const viewer = fixture.open(['https://i.scdn.co/image/large', 'https://i.scdn.co/image/small']);
  assert.equal(viewer.image.src, 'https://i.scdn.co/image/large');
  viewer.image.emit('error');
  assert.equal(viewer.image.src, 'https://i.scdn.co/image/small');
  viewer.image.emit('error');
  assert.equal(viewer.status.textContent, 'Album artwork unavailable');
  assert.equal(viewer.button('Reset zoom').disabled, true);
  viewer.dialog.emit('cancel');
  assert.equal(viewer.dialog.isConnected, false);
  assert.equal(fixture.document.activeElement, viewer.opener);
});

test('closing discards pending artwork and restores focus if the cover was replaced', () => {
  const fixture = setup();
  const first = fixture.open();
  first.opener.remove();
  first.button('Close').emit('click');
  assert.equal(fixture.document.activeElement, fixture.fallback);
  const second = fixture.open(['https://i.scdn.co/image/next']);
  second.resize(500, 400);
  second.load();
  first.image.emit('error');
  first.load(800, 100);
  assert.equal(second.dialog.open, true);
  assert.equal(second.image.src, 'https://i.scdn.co/image/next');
  assert.equal(second.image.style.height, '400px');
});

test('closing returns focus to the bar when the expansion button is hidden', () => {
  const fixture = setup();
  const viewer = fixture.open();
  viewer.opener.hidden = true;
  viewer.button('Close').emit('click');
  assert.equal(fixture.document.activeElement, fixture.fallback);
});

const albumId = '0123456789abcdef01234567';
const nextId = 'abcdef0123456789abcdef01';
const artworkUrl = (variant, id = albumId) => `https://i.scdn.co/image/ab67616d0000${variant}${id}`;
const albumItem = (id = albumId) => ({
  uri: 'spotify:track:example',
  album: { name: 'Example', images: [{ url: artworkUrl('1e02', id), width: 300 }] },
  metadata: {
    image_url: `spotify:image:ab67616d00001e02${id}`,
    image_xlarge_url: `spotify:image:ab67616d0000b273${id}`,
  },
});

test('each cover gets one separate expand button after repeated scans and a remount', () => {
  const fixture = setup();
  const bar = fixture.mount('button', artworkUrl('e1e0'));
  const sidebar = fixture.mount('a', artworkUrl('aab0'));
  const missing = fixture.mount('a');
  fixture.track(albumItem());
  fixture.track(albumItem());
  assert.equal(bar.host.children.length, 2);
  assert.equal(sidebar.host.children.length, 2);
  assert.equal(bar.expand.parentElement, bar.native.parentElement);
  assert.equal(sidebar.expand.parentElement, sidebar.native.parentElement);
  assert.equal(missing.expand, undefined);
  sidebar.host.remove();
  const replacement = fixture.mount('a', artworkUrl('aab0'));
  fixture.track(albumItem());
  assert.equal(sidebar.expand, undefined);
  assert.equal(replacement.expand.parentElement, replacement.native.parentElement);
  bar.image.src = 'https://i.scdn.co/image/episode';
  replacement.image.src = bar.image.src;
  fixture.track({ uri: 'spotify:episode:one' });
  assert.equal(bar.expand, undefined);
  assert.equal(replacement.expand, undefined);
});

test('opening prefers a high-resolution rendition of the clicked image and freezes it', () => {
  const fixture = setup();
  const bar = fixture.mount('button', artworkUrl('e1e0'));
  const sidebar = fixture.mount('a', artworkUrl('aab0'));
  fixture.track(albumItem());
  bar.expand.emit('click');
  const viewer = fixture.view();
  assert.equal(viewer.image.src, artworkUrl('b273'));
  viewer.resize(500, 400);
  viewer.load();
  wheel(viewer.stage, -240);
  bar.image.src = artworkUrl('e1e0', nextId);
  fixture.track(albumItem(nextId));
  assert.equal(viewer.image.src, artworkUrl('b273'));
  assert.equal(viewer.image.style.width, '800px');
  viewer.button('Close').emit('click');

  sidebar.expand.emit('click');
  const staleSidebar = fixture.view();
  assert.equal(staleSidebar.image.src, artworkUrl('aab0'));
  staleSidebar.image.emit('error');
  assert.equal(staleSidebar.status.textContent, 'Album artwork unavailable');
  staleSidebar.button('Close').emit('click');

  bar.expand.emit('click');
  const next = fixture.view();
  assert.equal(next.image.src, artworkUrl('b273', nextId));
  next.resize(500, 400);
  next.load();
  assert.equal(next.image.style.width, '400px');
  next.image.emit('error');
  assert.equal(next.image.src, bar.image.src);
});

test('a larger rendered cover takes priority over smaller matching metadata', () => {
  const fixture = setup();
  const sidebar = fixture.mount('a', artworkUrl('aab0'));
  sidebar.image.naturalWidth = 640;
  const item = albumItem();
  delete item.metadata.image_xlarge_url;
  fixture.track(item);
  sidebar.expand.emit('click');
  assert.equal(fixture.view().image.src, sidebar.image.src);
});

test('a still-displayed album cover opens after playback state has moved on', () => {
  const fixture = setup();
  const sidebar = fixture.mount('a', artworkUrl('aab0'));
  fixture.track(albumItem());
  fixture.track({ uri: 'spotify:episode:one' });
  assert.ok(sidebar.expand);
  sidebar.expand.emit('click');
  assert.equal(fixture.view().image.src, sidebar.image.src);
});
