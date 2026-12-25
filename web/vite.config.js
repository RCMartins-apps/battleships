import { defineConfig, normalizePath } from 'vite'
import { readFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'

const backend = '127.0.0.1:' + (process.env.BATTLESHIPS_PORT || '8080')
const linked = normalizePath(fileURLToPath(new URL('./generated/main.js', import.meta.url)))
const sourceRoots = ['client', 'shared'].map(project =>
  new URL('../' + project + '/src/main/scala/', import.meta.url).href)

// Scala.js maps include remote URLs and paths from dependency authors' machines.
// Let Vite embed local game sources only. Keep the original mappings for debugging.
const scalaSources = {
  name: 'scala-js-sources',
  apply: 'serve',
  async load(id) {
    if (id.split('?')[0] !== linked) return
    const code = await readFile(linked, 'utf8')
    if (!code.includes('//# sourceMappingURL=main.js.map')) return code
    const map = JSON.parse(await readFile(linked + '.map', 'utf8'))
    map.sources = map.sources.map(source => sourceRoots.some(root => source.startsWith(root))
      ? normalizePath(fileURLToPath(source))
      : 'virtual:' + source)
    return { code: code.replace('//# sourceMappingURL=main.js.map', ''), map }
  }
}

export default defineConfig({
  build: { minify: "terser", terserOptions: { module: true, compress: { passes: 2 } } },
  plugins: [scalaSources, {
    name: "production-scala-js",
    apply: "build",
    transformIndexHtml: {
      order: "pre",
      handler: html => html.replace("/generated/main.js", "/optimized/main.js")
    }
  }],
  server: {
    strictPort: true,
    proxy: {
      '/health': 'http://' + backend,
      '/api': 'http://' + backend,
      '/ws': { target: 'ws://' + backend, ws: true }
    }
  }
})
