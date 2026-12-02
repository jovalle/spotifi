(function artwork() {
  const bar = ':is([data-testid="now-playing-bar"], .main-nowPlayingBar-nowPlayingBar)';
  const sidebar = '[data-testid="cover-art-slot"]';
  const barCover = `${bar} :is([data-testid="cover-art-button"], [data-testid="cover-art-container"] a[href], .main-nowPlayingWidget-coverArt a[href])`;
  const coverSelector = `${barCover}, ${sidebar} a[href]`;
  const coverRegion = `${bar}, ${sidebar}`;
  const expandSelector = '[data-jsh-artwork-expand]';
  const mounted = new Map();
  let activeDialog;
  let styled = false;

  function addStyles() {
    if (styled) return;
    styled = true;
    const style = document.createElement('style');
    style.textContent = `
      [data-jsh-artwork-host="static"] { position: relative; }
      [data-jsh-artwork-expand] {
        position: absolute; z-index: 2; top: 4px; right: 4px; width: 24px; height: 24px;
        display: grid; place-items: center; padding: 0; border: 0; border-radius: 4px;
        background: #121212e6; color: #fff; cursor: pointer; opacity: 0; pointer-events: none;
      }
      [data-testid="cover-art-slot"] [data-jsh-artwork-expand] {
        top: 8px; right: 8px; width: 32px; height: 32px;
      }
      [data-jsh-artwork-host]:is(:hover, :focus-within) > [data-jsh-artwork-expand] {
        opacity: 1; pointer-events: auto;
      }
      [data-jsh-artwork-expand]:hover { background: #353535; }
      [data-jsh-artwork-expand]:focus-visible { outline: 2px solid #fff; outline-offset: 1px; }
      .jsh-artwork-viewer {
        position: fixed; inset: 0; box-sizing: border-box; margin: 0; padding: 0; border: 0;
        width: 100%; height: 100%; max-width: none; max-height: none; overflow: hidden;
        background: #080808; color: #fff;
      }
      .jsh-artwork-viewer[open] { display: grid; grid-template-rows: auto minmax(0, 1fr); }
      .jsh-artwork-toolbar { display: flex; justify-content: flex-end; gap: 4px; padding: 8px 12px; }
      .jsh-artwork-toolbar button {
        display: grid; place-items: center; width: 36px; height: 36px;
        padding: 0; border: 0; border-radius: 4px;
        background: #272727; color: inherit; cursor: pointer;
      }
      .jsh-artwork-toolbar button:hover:not(:disabled) { background: #404040; }
      .jsh-artwork-toolbar button:focus-visible { outline: 2px solid #fff; outline-offset: 1px; }
      .jsh-artwork-toolbar button:disabled { opacity: .45; cursor: default; }
      .jsh-artwork-stage {
        position: relative; display: grid; place-items: center; overflow: hidden;
        touch-action: none; user-select: none; overscroll-behavior: contain;
      }
      .jsh-artwork-stage[data-zoomed] { cursor: grab; }
      .jsh-artwork-stage[data-dragging] { cursor: grabbing; }
      .jsh-artwork-stage img {
        position: absolute; left: 50%; top: 50%; translate: -50% -50%;
        max-width: none; max-height: none;
      }
    `;
    document.head.append(style);
  }

  function openViewer({ sources, title }, opener) {
    if (activeDialog || !sources.length) return;
    addStyles();
    const dialog = document.createElement('dialog');
    dialog.className = 'jsh-artwork-viewer';
    dialog.setAttribute('aria-label', 'Album artwork');
    const toolbar = document.createElement('div');
    toolbar.className = 'jsh-artwork-toolbar';
    const stage = document.createElement('div');
    stage.className = 'jsh-artwork-stage';
    const image = document.createElement('img');
    image.alt = title ? `Album artwork for ${title}` : 'Album artwork';
    image.draggable = false;
    image.hidden = true;
    const status = document.createElement('div');
    status.setAttribute('role', 'status');
    status.textContent = 'Loading artwork…';
    stage.append(image, status);
    dialog.append(toolbar, stage);
    activeDialog = dialog;

    let sourceIndex = 0;
    let ready = false;
    let fit = 0;
    let zoom = 1;
    let x = 0;
    let y = 0;
    let drag;

    function button(label, path, action) {
      const control = document.createElement('button');
      control.type = 'button';
      control.setAttribute('aria-label', label);
      control.innerHTML = `<svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="${path}"/></svg>`;
      control.addEventListener('click', action);
      toolbar.append(control);
      return control;
    }

    const zoomOut = button('Zoom out', 'M5 12h14', () => zoomAt(zoom / Math.SQRT2));
    const zoomIn = button('Zoom in', 'M5 12h14m-7-7v14', () => zoomAt(zoom * Math.SQRT2));
    const reset = button('Reset zoom', 'M3 7V5a2 2 0 0 1 2-2h2m10 0h2a2 2 0 0 1 2 2v2m0 10v2a2 2 0 0 1-2 2h-2M7 21H5a2 2 0 0 1-2-2v-2M12 12h.01', () => {
      zoom = 1;
      x = y = 0;
      render();
    });
    const close = button('Close', 'M18 6L6 18M6 6l12 12', dismiss);
    close.autofocus = true;

    function render() {
      zoomIn.disabled = !fit || zoom === 4;
      zoomOut.disabled = reset.disabled = !fit || zoom === 1;
      if (!fit) return;
      const width = image.naturalWidth * fit * zoom;
      const height = image.naturalHeight * fit * zoom;
      const limitX = Math.max(0, (width - stage.clientWidth) / 2);
      const limitY = Math.max(0, (height - stage.clientHeight) / 2);
      x = Math.max(-limitX, Math.min(limitX, x));
      y = Math.max(-limitY, Math.min(limitY, y));
      image.style.width = `${width}px`;
      image.style.height = `${height}px`;
      image.style.transform = `translate(${x}px, ${y}px)`;
      if (zoom > 1) stage.dataset.zoomed = '';
      else {
        delete stage.dataset.zoomed;
        endDrag(drag?.id);
      }
    }

    function resize() {
      if (!ready || !stage.clientWidth || !stage.clientHeight) return;
      const nextFit = Math.min(stage.clientWidth / image.naturalWidth, stage.clientHeight / image.naturalHeight);
      if (fit) {
        x *= nextFit / fit;
        y *= nextFit / fit;
      }
      fit = nextFit;
      render();
    }

    function zoomAt(next, pointerX = 0, pointerY = 0) {
      if (!fit) return;
      next = Math.min(4, Math.max(1, next));
      const ratio = next / zoom;
      x = pointerX - (pointerX - x) * ratio;
      y = pointerY - (pointerY - y) * ratio;
      zoom = next;
      render();
    }

    function endDrag(id) {
      if (!drag || drag.id !== id) return;
      drag = null;
      delete stage.dataset.dragging;
      if (stage.hasPointerCapture(id)) stage.releasePointerCapture(id);
    }

    const observer = new ResizeObserver(resize);
    function dismiss() {
      if (activeDialog !== dialog) return;
      activeDialog = null;
      endDrag(drag?.id);
      observer.disconnect();
      dialog.close();
      dialog.remove();
      const focusTargets = [opener, document.querySelector(`${bar} ${expandSelector}`), document.querySelector(barCover)];
      for (const target of focusTargets) {
        if (!target?.isConnected) continue;
        target.focus({ preventScroll: true });
        if (document.activeElement === target) break;
      }
    }

    dialog.addEventListener('cancel', (event) => {
      event.preventDefault();
      dismiss();
    });
    image.addEventListener('load', () => {
      if (activeDialog !== dialog) return;
      ready = true;
      image.hidden = false;
      status.hidden = true;
      resize();
    });
    image.addEventListener('error', () => {
      if (activeDialog !== dialog) return;
      sourceIndex++;
      if (sources[sourceIndex]) image.src = sources[sourceIndex];
      else status.textContent = 'Album artwork unavailable';
    });
    stage.addEventListener('wheel', (event) => {
      if (event.ctrlKey || event.metaKey) return;
      event.preventDefault();
      const frame = stage.getBoundingClientRect();
      const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? frame.height : 1;
      zoomAt(zoom * 2 ** (-event.deltaY * unit / 240),
        event.clientX - frame.left - frame.width / 2, event.clientY - frame.top - frame.height / 2);
    }, { passive: false });
    stage.addEventListener('pointerdown', (event) => {
      if (!fit || zoom === 1 || drag || !event.isPrimary || event.button !== 0) return;
      stage.setPointerCapture(event.pointerId);
      drag = { id: event.pointerId, x: event.clientX, y: event.clientY };
      stage.dataset.dragging = '';
    });
    stage.addEventListener('pointermove', (event) => {
      if (!drag || drag.id !== event.pointerId) return;
      x += event.clientX - drag.x;
      y += event.clientY - drag.y;
      drag.x = event.clientX;
      drag.y = event.clientY;
      render();
    });
    for (const type of ['pointerup', 'pointercancel', 'lostpointercapture']) {
      stage.addEventListener(type, (event) => endDrag(event.pointerId));
    }

    render();
    document.body.append(dialog);
    dialog.showModal();
    close.focus({ preventScroll: true });
    observer.observe(stage);
    image.src = sources[0];
  }

  function coverUrl(value) {
    if (typeof value !== 'string') return null;
    if (value.startsWith('https://')) return value;
    const spotifyImage = /^spotify:image:([0-9a-f]{40})$/i.exec(value);
    return spotifyImage ? `https://i.scdn.co/image/${spotifyImage[1]}` : null;
  }

  function artworkIdentity(url) {
    // Spotify's square album renditions encode size and format before a shared asset ID.
    const rendition = /^https:\/\/i\.scdn\.co\/image\/ab67616d0000[0-9a-f]{4}([0-9a-f]{24})(?:[?#]|$)/i.exec(url);
    return rendition ? rendition[1].toLowerCase() : url;
  }

  function coverSnapshot(cover, item) {
    if (!cover) return null;
    const rendered = coverUrl(cover.currentSrc) || coverUrl(cover.src);
    if (!rendered) return null;
    const identity = artworkIdentity(rendered);
    if (!/^spotify:(track|local):/.test(item?.uri || '')) {
      return identity !== rendered || cover.closest('a[href^="/album/"]') ?
        { sources: [rendered], title: cover.alt || '' } : null;
    }
    const metadata = item.metadata || {};
    const visibleWidth = cover.naturalWidth || 0;
    const candidates = [
      [metadata.image_xlarge_url, 640], [metadata.image_large_url, 640],
      ...(item.album?.images || []).map(({ url, width }) => [url, width || 0]),
      [metadata.image_url, 300], [metadata.image_small_url, 64],
    ].map(([url, width]) => ({ url: coverUrl(url), width }))
      .filter(({ url }) => url && artworkIdentity(url) === identity)
      .sort((a, b) => b.width - a.width);
    const preferred = candidates.find(({ width }) => width >= visibleWidth)?.url;
    return {
      sources: preferred && preferred !== rendered ? [preferred, rendered] : [rendered],
      title: (candidates.length && (item.album?.name || metadata.album_title)) || cover.alt || '',
    };
  }

  function syncCoverButtons() {
    const player = window.Spicetify.Player;
    const desired = new Map();
    for (const cover of document.querySelectorAll(coverSelector)) {
      const host = cover.parentElement;
      if (!host || host.closest('a, button') || desired.has(host)) continue;
      if (coverSnapshot(cover.querySelector('img'), player.data?.item)) desired.set(host, cover);
    }
    for (const [host, { cover, button }] of mounted) {
      if (desired.get(host) === cover && button.parentElement === host) continue;
      button.remove();
      delete host.dataset.jshArtworkHost;
      mounted.delete(host);
    }
    for (const [host, cover] of desired) {
      if (mounted.has(host)) continue;
      const button = document.createElement('button');
      button.type = 'button';
      button.dataset.jshArtworkExpand = '';
      button.setAttribute('aria-haspopup', 'dialog');
      button.setAttribute('aria-label', 'View album artwork');
      button.title = 'View album artwork';
      button.innerHTML = '<svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24"><path fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 3H5a2 2 0 0 0-2 2v3m18 0V5a2 2 0 0 0-2-2h-3M3 16v3a2 2 0 0 0 2 2h3m8 0h3a2 2 0 0 0 2-2v-3"/></svg>';
      button.addEventListener('click', (event) => {
        const snapshot = coverSnapshot(cover.querySelector('img'), player.data?.item);
        if (!snapshot) return;
        event.stopPropagation();
        openViewer(snapshot, button);
      });
      host.dataset.jshArtworkHost = window.getComputedStyle(host).position;
      host.append(button);
      mounted.set(host, { cover, button });
    }
  }

  function start() {
    const player = window.Spicetify?.Player;
    if (!document.body || !player?.addEventListener) {
      setTimeout(start, 250);
      return;
    }
    addStyles();
    let queued = false;
    function schedule() {
      if (queued) return;
      queued = true;
      requestAnimationFrame(() => {
        queued = false;
        syncCoverButtons();
      });
    }
    new MutationObserver((records) => {
      const changed = records.some(({ target, type, addedNodes, removedNodes }) => {
        if (type === 'attributes') return target.closest(coverSelector);
        const nodes = [...addedNodes, ...removedNodes];
        if (target.closest?.(coverRegion) && nodes.some((node) => !node.matches?.(expandSelector))) return true;
        return nodes.some((node) => node.matches?.(coverRegion) || node.querySelector?.(coverRegion));
      });
      if (changed) schedule();
    }).observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['src', 'srcset', 'href'] });
    player.addEventListener('songchange', schedule);
    syncCoverButtons();
  }

  start();
})();
