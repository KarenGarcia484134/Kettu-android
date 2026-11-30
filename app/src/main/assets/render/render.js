'use strict'

// Draws a formula, a Mermaid diagram or an SVG picture into #stage for the app to take a
// snapshot of. Nothing here reaches the network: the page's CSP allows only its own files.

// Mermaid leaves what it measures, and what it fails on, in the page; only the stage may be drawn.
function stage(kind) {
  for (const child of [...document.body.children]) if (child.id !== 'stage') child.remove()
  const element = document.getElementById('stage')
  element.className = kind
  element.removeAttribute('style')
  element.textContent = ''
  return element
}

function size(element) {
  const box = element.getBoundingClientRect()
  return { width: Math.ceil(box.width), height: Math.ceil(box.height) }
}

// KaTeX's fonts load only once a formula uses them, after it was measured with a fallback's
// narrower glyphs; all of them load first, from the app's own files.
let fontsLoaded = null

function loadFonts() {
  fontsLoaded ??= Promise.all([...document.fonts].map((face) => face.load().catch(() => null)))
  return fontsLoaded
}

// Commands that reach outside the formula stay off, and nothing can grow without bound.
const TEX = { throwOnError: true, trust: false, strict: 'ignore', output: 'html', maxSize: 20, maxExpand: 1000 }

window.kettuMath = async function (tex, display, color, fontSize) {
  await loadFonts()
  const element = stage(display ? 'display' : 'math')
  element.style.color = color
  element.style.fontSize = fontSize + 'px'
  try {
    katex.render(tex, element, { ...TEX, displayMode: display })
  } catch (error) {
    element.textContent = ''
    if (error instanceof katex.ParseError) {
      const start = Number.isInteger(error.position) ? error.position : tex.length
      return { ok: false, message: error.rawMessage || error.message, start }
    }
    return { ok: false, message: String(error), start: 0 }
  }
  if (display) return { ok: true, ...size(element) }
  // A blank box on the baseline says where the text around an inline formula sits.
  const mark = document.createElement('span')
  mark.style.cssText = 'display:inline-block;width:0;height:0;vertical-align:baseline'
  element.appendChild(mark)
  const baseline = mark.getBoundingClientRect().top - element.getBoundingClientRect().top
  return { ok: true, ...size(element), baseline }
}

let mermaidLoaded = null

function loadMermaid() {
  if (!mermaidLoaded) {
    mermaidLoaded = new Promise((resolve, reject) => {
      const script = document.createElement('script')
      script.src = 'mermaid.min.js'
      script.onload = resolve
      script.onerror = () => reject(new Error('Mermaid did not load'))
      document.head.appendChild(script)
    })
  }
  return mermaidLoaded
}

let drawn = 0

window.kettuMermaid = async function (code, variables) {
  await loadMermaid()
  mermaid.initialize({
    startOnLoad: false,
    securityLevel: 'strict',
    suppressErrorRendering: true,
    theme: 'base',
    themeVariables: variables,
    themeCSS: '.node rect, .node polygon { rx: 8px; ry: 8px; } .cluster rect { rx: 10px; ry: 10px; stroke-dasharray: 4 3; }',
    flowchart: { htmlLabels: false, padding: 14 },
  })
  let svg
  try {
    svg = (await mermaid.render('kettu-mermaid-' + ++drawn, code)).svg
  } catch (error) {
    stage('picture')
    return { ok: false, message: error && error.message ? error.message : String(error) }
  }
  // Mermaid sizes its SVG to its container, so the picture takes the size its view box gives it.
  // When Mermaid emits HTML tags such as unclosed <br> inside foreignObject labels, strict XML
  // parsing yields a parsererror; falling back to the HTML parser lets XMLSerializer produce valid XML.
  const xmlRoot = new DOMParser().parseFromString(svg, 'image/svg+xml').documentElement
  const root =
    xmlRoot && xmlRoot.nodeName === 'svg'
      ? xmlRoot
      : new DOMParser().parseFromString(svg, 'text/html').querySelector('svg')
  if (!root || root.nodeName !== 'svg') return { ok: false, message: '' }
  const [, , rawW, rawH] = (root.getAttribute('viewBox') || '').split(/[\s,]+/).map(Number)
  if (!Number.isFinite(rawW) || !Number.isFinite(rawH) || rawW <= 0 || rawH <= 0) {
    return { ok: false, message: '' }
  }
  const scale = Math.min(1, 2048 / Math.max(rawW, rawH))
  root.setAttribute('width', String(Math.ceil(rawW * scale)))
  root.setAttribute('height', String(Math.ceil(rawH * scale)))
  root.removeAttribute('style')
  return picture(root)
}

// The block's first <svg>: the HTML parser takes what agents write for a web page, which an
// image's strict XML parser rejects, and serializing gives it back as XML.
window.kettuSvg = async function (code) {
  const svg = new DOMParser().parseFromString(code, 'text/html').querySelector('svg')
  if (!svg) return { ok: false, message: '' }
  return picture(svg)
}

// As an image, none of the SVG's scripts run and nothing it references loads.
async function picture(svg) {
  const xml = new XMLSerializer().serializeToString(svg)
  const element = stage('picture')
  const image = new Image()
  image.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml)
  try {
    await image.decode()
  } catch {
    return { ok: false, message: '' }
  }
  element.appendChild(image)
  const title = svg.querySelector('title')
  return { ok: true, ...size(element), title: title ? title.textContent.trim() : null }
}
