(() => {
  const { MindMap, unzipSync } = XmindPreviewRuntime;
  const canvas = document.getElementById('map');
  const sheetsBar = document.getElementById('sheets');
  const sheetSelect = document.getElementById('sheet');
  const error = document.getElementById('error');
  const archive = document.getElementById('archive');
  let map;

  function readWorkbook(bytes) {
    const accepted = new Set();
    const files = unzipSync(bytes, {
      filter: ({ name, originalSize }) => {
        if (!['content.json', 'content.xml', '/content.xml'].includes(name)) return false;
        if (accepted.has(name) || originalSize > 8 * 1024 * 1024) throw new RangeError('Invalid workbook entry');
        accepted.add(name);
        return true;
      }
    });
    const decoder = new TextDecoder('utf-8', { fatal: true });
    if (files['content.json']) {
      return JSON.parse(decoder.decode(files['content.json'])).map(sheet => ({
        title: sheet.title,
        root: sheet.rootTopic
      }));
    }
    const source = files['content.xml'] || files['/content.xml'];
    if (!source) throw new Error('Workbook content is missing');
    const markup = decoder.decode(source);
    if (markup.includes('<!DOCTYPE')) throw new Error('Unsupported workbook XML');
    const xml = new DOMParser().parseFromString(markup, 'application/xml');
    if (xml.documentElement.localName !== 'xmap-content') throw new Error('Invalid workbook XML');
    return children(xml.documentElement, 'sheet').map(sheet => ({
      title: child(sheet, 'title')?.textContent,
      root: child(sheet, 'topic')
    }));
  }

  function children(element, name) {
    return Array.from(element?.children || []).filter(child => child.localName === name);
  }

  function child(element, name) {
    return children(element, name)[0];
  }

  function normalize(root) {
    let nodeCount = 0;
    function walk(topic, depth) {
      if (!topic || ++nodeCount > 3000 || depth > 80) throw new RangeError('Unsupported topic tree');
      const legacy = topic.nodeType === Node.ELEMENT_NODE;
      const title = legacy ? child(topic, 'title')?.textContent : topic.title;
      const attached = legacy
        ? children(child(topic, 'children'), 'topics')
          .filter(group => group.getAttribute('type') === 'attached')
          .flatMap(group => children(group, 'topic'))
        : topic.children?.attached || [];
      return {
        data: { text: typeof title === 'string' ? title.slice(0, 4000) : '' },
        children: attached.map(item => walk(item, depth + 1))
      };
    }
    return walk(root, 0);
  }

  function showError() {
    sheetsBar.hidden = true;
    canvas.hidden = true;
    error.hidden = false;
  }

  try {
    const bytes = Uint8Array.from(atob(archive.textContent), char => char.charCodeAt(0));
    archive.remove();
    const sheets = readWorkbook(bytes);
    if (!sheets.length || sheets.length > 200) throw new RangeError('Unsupported sheet count');
    for (const [index, sheet] of sheets.entries()) {
      const option = document.createElement('option');
      option.value = String(index);
      option.textContent = typeof sheet.title === 'string' && sheet.title.trim() ? sheet.title : String(index + 1);
      sheetSelect.append(option);
    }
    sheetsBar.hidden = sheets.length === 1;

    function fitAfterRender() {
      function fit() {
        map.off('node_tree_render_end', fit);
        map.view.fit();
      }
      map.on('node_tree_render_end', fit);
    }

    function displaySheet() {
      try {
        const data = normalize(sheets[Number(sheetSelect.value)].root);
        if (map) {
          fitAfterRender();
          map.setData(data);
          return;
        }
        const dark = document.querySelector('meta[name="color-scheme"]').content === 'dark';
        map = new MindMap({
          el: canvas, data, readonly: true, layout: 'mindMap', fitPadding: 20,
          themeConfig: dark ? {
            backgroundColor: '#1c1c1e', lineColor: '#9daaf1',
            root: { fillColor: '#565da6', color: '#ffffff' },
            second: { fillColor: '#303044', color: '#ffffff' },
            node: { fillColor: '#303044', color: '#ffffff' }
          } : {},
          mousewheelAction: 'zoom'
        });
        fitAfterRender();
      } catch {
        showError();
      }
    }

    sheetSelect.addEventListener('change', displaySheet);
    const observer = new ResizeObserver(() => {
      if (!canvas.clientWidth || !canvas.clientHeight) return;
      if (map) map.resize();
      else displaySheet();
    });
    observer.observe(canvas);
  } catch {
    showError();
  }
})();
