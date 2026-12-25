import { defineConfig } from 'vite'

export default defineConfig({
  build: { minify: "terser", terserOptions: { module: true, compress: { passes: 2 } } },
  plugins: [{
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
      '/health': 'http://127.0.0.1:8080',
      '/api': 'http://127.0.0.1:8080',
      '/ws': { target: 'ws://127.0.0.1:8080', ws: true }
    }
  }
})
