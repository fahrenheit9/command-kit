import { readFileSync } from 'node:fs'
import { defineConfig } from 'vitepress'

const repository = 'https://github.com/fahrenheit9/command-kit'
const readme = readFileSync(new URL('../../README.md', import.meta.url), 'utf8')
const [stable, snapshot] = Array.from(readme.matchAll(/<version>(.*?)<\/version>/g), match => match[1])

if (!stable || !snapshot?.endsWith('-SNAPSHOT')) {
  throw new Error('Expected stable and snapshot Maven versions in README.md')
}

export default defineConfig({
  base: '/command-kit/',
  title: 'Command Kit',
  description: 'A synchronous, type-safe command bus for Java 21 and Spring.',
  srcExclude: ['adr/**'],
  head: [['link', { rel: 'icon', href: '/command-kit/mark.svg' }]],
  markdown: {
    config(md) {
      md.core.ruler.before('normalize', 'command-kit-versions', state => {
        state.src = state.src.replaceAll('__STABLE__', stable).replaceAll('__SNAPSHOT__', snapshot)
      })
    }
  },
  themeConfig: {
    logo: '/mark.svg',
    search: { provider: 'local' },
    outline: { level: [2, 3] },
    socialLinks: [{ icon: 'github', link: repository }],
    nav: [
      { text: 'Guide', link: '/guide/quickstart', activeMatch: '/guide/(?!examples)' },
      { text: 'Examples', link: '/guide/examples' },
      { text: 'Javadoc', link: '/javadoc/index.html', target: '_blank' },
      { text: 'Versions', items: [
        { text: 'Stable · ' + stable, link: repository + '/tree/v' + stable },
        { text: 'Development · ' + snapshot, link: '/guide/installation#snapshots' },
        { text: 'Release notes', link: repository + '/releases' }
      ] }
    ],
    sidebar: [
      { text: 'Getting started', items: [
        { text: 'Quick start', link: '/guide/quickstart' },
        { text: 'Installation', link: '/guide/installation' }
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
        { text: 'Spring Security', link: '/guide/security' },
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
        { text: 'Sequence diagrams', link: '/guide/sequences' },
        { text: 'Releases and resources', link: '/guide/releases' }
      ] }
    ],
    editLink: { pattern: repository + '/edit/main/docs/:path' },
    footer: {
      message: 'Released under the MIT license.',
      copyright: 'Created by <a href="https://www.adrienhoudart.be/">Adrien Houdart</a>'
    }
  }
})
