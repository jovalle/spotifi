(function addFolderCovers() {
  const size = 128;
  const colors = ['#193f5b', '#244c42', '#593748', '#563e26', '#394366', '#524360'];
  const covers = new Map();
  const coverSelector = '[data-jsh-folder-cover]';
  const rowSelector = '[role="row"]';
  // Spotify uses different artwork placeholders for library lists and grids.
  const listArtworkSelector = '.s43kB39VgV0AXSUtdg8K';
  const artworkSelector = `${listArtworkSelector}, .main-card-imagePlaceholder, .main-cardImage-imagePlaceholder`;

  function folderMark(name) {
    if (typeof name !== 'string') return null;
    const title = name.trim();
    const number = title.match(/^(\p{Nd}+)(?=$|[\s\p{P}])/u);
    if (number) return number[1];

    const initials = [];
    for (const word of title.match(/[\p{L}\p{M}\p{N}]+/gu) || []) {
      const letter = word.match(/\p{L}\p{M}*/u);
      if (letter) initials.push(letter[0].toUpperCase());
      if (initials.length === 2) break;
    }
    return initials.join('') || null;
  }

  function folderCover(uri, name) {
    const mark = folderMark(name);
    if (!mark) return null;
    const key = `${uri}\n${mark}`;
    if (covers.has(key)) return covers.get(key);

    try {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = size;
      const paint = canvas.getContext('2d');
      if (!paint) return null;

      let hash = 0;
      for (const character of uri) hash = Math.imul(hash, 31) + character.codePointAt(0);
      paint.fillStyle = colors[(hash >>> 0) % colors.length];
      paint.fillRect(0, 0, size, size);
      paint.fillStyle = '#fff';
      paint.font = 'bold 76px system-ui';
      paint.textAlign = 'center';
      paint.textBaseline = 'middle';
      paint.fillText(mark, size / 2, size / 2, size - 16);

      const image = canvas.toDataURL('image/png');
      if (image === 'data:,') return null;
      if (covers.size >= 128) covers.delete(covers.keys().next().value);
      covers.set(key, image);
      return image;
    } catch {
      return null;
    }
  }

  function libraryItem(row, uri) {
    const key = Object.getOwnPropertyNames(row).find((name) => name.startsWith('__reactFiber$'));
    let fiber = row[key];
    if (fiber?.alternate) {
      let root = fiber;
      while (root.return) root = root.return;
      // Compact grid can omit the title from the DOM, so read the committed model.
      if (root.alternate && root.stateNode?.current === root.alternate) fiber = fiber.alternate;
    }
    for (let level = 0; fiber && level < 40; fiber = fiber.return, level += 1) {
      const item = fiber.memoizedProps?.libraryItem;
      const alternate = fiber.alternate?.memoizedProps?.libraryItem;
      if (item && (!uri || item.uri === uri)) return item;
      if (alternate && alternate.uri === uri) return alternate;
    }
    return null;
  }

  function syncFolderCover(row) {
    const image = row.querySelector(coverSelector);
    const title = row.querySelector('[id^="listrow-title-"]');
    const cardLabel = row.querySelector('[aria-labelledby^="card-title-"]')?.getAttribute('aria-labelledby');
    const uri = title?.id.slice('listrow-title-'.length) || cardLabel?.slice('card-title-'.length);
    const item = libraryItem(row, uri);
    if (item?.type !== 'folder' || !item.uri) {
      image?.remove();
      return;
    }

    const artwork = row.querySelector(artworkSelector);
    const slot = artwork || title;
    const name = (title || (cardLabel && document.getElementById(cardLabel)))?.textContent.trim() || item.name;
    const source = slot && folderCover(item.uri, name);
    if (!source) {
      image?.remove();
      return;
    }
    if (image?.parentElement === slot) {
      if (image.src !== source) image.src = source;
      return;
    }

    image?.remove();
    const cover = document.createElement('img');
    cover.alt = '';
    cover.draggable = false;
    cover.dataset.jshFolderCover = artwork ? 'artwork' : 'compact';
    cover.addEventListener('error', () => cover.remove(), { once: true });
    cover.src = source;
    slot.prepend(cover);
  }

  const style = document.createElement('style');
  style.textContent = `
    ${coverSelector} { display: block; object-fit: cover; pointer-events: none; }
    ${listArtworkSelector}:has(> [data-jsh-folder-cover="artwork"]) { position: relative; }
    [data-jsh-folder-cover="artwork"] { position: absolute; inset: 0; width: 100%; height: 100%; }
    [data-jsh-folder-cover="compact"] {
      flex: none; width: 20px; height: 20px; margin-inline-end: 6px; border-radius: 3px;
    }
  `;
  document.head.append(style);

  let library;
  let queued = false;
  function scheduleScan() {
    if (queued) return;
    queued = true;
    requestAnimationFrame(() => {
      queued = false;
      for (const row of library?.querySelectorAll(rowSelector) || []) syncFolderCover(row);
    });
  }

  const rowObserver = new MutationObserver((records) => {
    const changed = records.some(({ type, addedNodes, removedNodes }) => type !== 'childList' ||
      [...addedNodes, ...removedNodes].some((node) => node.nodeType !== 1 || !node.matches(coverSelector)));
    if (changed) scheduleScan();
  });

  function findLibrary() {
    if (library?.isConnected) return;
    rowObserver.disconnect();
    library = document.getElementById('Desktop_LeftSidebar_Id');
    if (!library) return;
    rowObserver.observe(library, {
      subtree: true, childList: true, characterData: true, attributes: true,
      attributeFilter: ['id', 'aria-label', 'aria-labelledby'],
    });
    scheduleScan();
  }

  new MutationObserver(findLibrary).observe(document.body, { childList: true, subtree: true });
  findLibrary();
})();
