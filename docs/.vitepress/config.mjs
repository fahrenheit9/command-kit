import { renderMermaidSVG } from 'beautiful-mermaid'
import { readFileSync } from 'node:fs'
import { defineConfig } from 'vitepress'

const repository = 'https://github.com/fahrenheit9/writ'
const readme = readFileSync(new URL('../../README.md', import.meta.url), 'utf8')
const diagram = readme.match(/<!-- cqrs -->\s*```mermaid\s+([\s\S]*?)```/)
if (!diagram) {
  throw new Error('Expected a CQRS Mermaid diagram in README.md')
}

const svg = renderMermaidSVG(diagram[1], { padding: 16, layerSpacing: 28, font: 'system-ui' })
const cqrsImage = 'data:image/svg+xml;base64,' + Buffer.from(svg).toString('base64')

const [published, snapshot] = Array.from(readme.matchAll(/<version>(.*?)<\/version>/g), match => match[1])

const base = process.env.DOCS_BASE || '/writ/'
const release = process.env.DOCS_RELEASE
const preview = !release && published.startsWith('0.7.')
const stable = release || (preview ? snapshot : published)

if (!stable || !snapshot?.endsWith('-SNAPSHOT')) {
  throw new Error('Expected stable and snapshot Maven versions in README.md')
}

export default defineConfig({
  base,
  title: 'Writ',
  description: 'A synchronous, type-safe command bus for the write side of CQRS in Java 21+, Spring Framework and Spring Boot.',
  srcExclude: ['adr/**'],
  head: [['link', { rel: 'icon', href: base + 'mark.svg' }]],
  markdown: {
    config(md) {
      md.core.ruler.after('inline', 'javadoc-links', state => {
        for (const token of state.tokens) {
          for (const child of token.children || []) {
            if (child.type === 'link_open' && child.attrGet('href')?.startsWith('/javadoc/')) {
              child.attrSet('href', base + child.attrGet('href').slice(1))
              child.attrSet('target', '_blank')
              child.attrSet('rel', 'noopener noreferrer')
            }
          }
        }
      })
      md.core.ruler.before('normalize', 'writ-versions', state => {
        state.src = state.src.replace(/<!-- (dev|release) -->([\s\S]*?)<!-- end -->/g,
          (_, channel, body) => channel === (release ? 'release' : 'dev') ? body : '')
        if (preview) {
          state.src = state.src.replace(/https:\/\/central\.sonatype\.com\/artifact\/ovh\.fahrenheit\.writ\/[^/]+\/__STABLE__/g,
            '/guide/installation.html#snapshots')
            .replaceAll('/tree/v__STABLE__', '/tree/main')
            .replaceAll('Maven downloads the library from Central using its default configuration.',
              'Install the snapshot with `mvn install` from the repository root first.')
        }
        if (release) {
          state.src = state.src.replaceAll(repository + '/tree/main', repository + '/tree/v' + release)
            .replaceAll(repository + '/blob/main/', repository + '/blob/v' + release + '/')
        }
        state.src = state.src.replaceAll('__STABLE__', stable).replaceAll('__SNAPSHOT__', snapshot)
          .replaceAll('__CQRS_DIAGRAM__', cqrsImage)
      })
    }
  },
  themeConfig: {
    docsVersion: release || snapshot,
    logo: '/mark.svg',
    search: { provider: 'local' },
    outline: { level: [2, 3] },
    socialLinks: [{ icon: 'github', link: repository }],
    nav: [
      { text: 'Guide', link: '/guide/quickstart', activeMatch: '/guide/(?!examples)' },
      { text: 'Examples', link: '/guide/examples' },
      { text: 'Javadoc', link: '/javadoc/index.html', target: '_blank' },
      { component: 'VersionPicker' },
      { text: 'Releases', link: repository + '/releases' }
    ],
    sidebar: [
      { text: 'Getting started', items: [
        { text: 'Quick start', link: '/guide/quickstart' },
        { text: 'Installation', link: '/guide/installation' },
        { text: 'From Command Kit to Writ', link: '/guide/migration' }
      ] },
      { text: 'Core concepts', items: [
        { text: 'How commands run', link: '/guide/architecture' },
        { text: 'Plain Java', link: '/guide/java' },
        { text: 'Validation and interceptors', link: '/guide/pipeline' },
        { text: 'Gateway lifecycle and audit', link: '/guide/audit' },
        { text: 'Metrics, traces and logs', link: '/guide/observability' },
        { text: 'Context and metadata', link: '/guide/context' }
      ] },
      { text: 'Spring integration', items: [
        { text: 'Handler discovery', link: '/guide/spring' },
        { text: 'Boot configuration', link: '/guide/boot' },
        { text: 'Security & Authorization', link: '/guide/security' },
        { text: 'Spring Modulith and CQRS', link: '/guide/modulith' },
        { text: 'HTTP API', link: '/guide/http' },
        { text: 'OpenAPI', link: '/guide/openapi' },
        { text: 'TypeScript and Angular', link: '/guide/typescript' }
      ] },
      { text: 'Idempotency', items: [
        { text: 'Gateway and retries', link: '/guide/idempotency' },
        { text: 'PostgreSQL walkthrough', link: '/guide/postgresql' },
        { text: 'Storage and scopes', link: '/guide/storage' }
      ] },
      { text: 'Testing and examples', items: [
        { text: 'JMH benchmarks', link: '/guide/benchmarks' },
        { text: 'Testing commands', link: '/guide/testing' },
        { text: 'Run the examples', link: '/guide/examples' },
        { text: 'PostgreSQL observability', link: '/guide/postgresql-observability' }
      ] },
      { text: 'Reference', items: [
        { text: 'API compatibility (main)', link: 'https://fahrenheit9.github.io/writ/compatibility/', target: '_blank' },
        { text: 'Coverage (main)', link: 'https://fahrenheit9.github.io/writ/coverage/', target: '_blank' },
        { text: 'Sequence diagrams', link: '/guide/sequences' },
        { text: 'Releases and resources', link: '/guide/releases' }
      ] }
    ],
    editLink: release ? undefined : { pattern: repository + '/edit/main/docs/:path' },
    footer: {
      message: 'Released under the MIT license.',
      copyright: 'Created by <a href="https://www.adrienhoudart.be/">Adrien Houdart</a>'
    }
  }
})
