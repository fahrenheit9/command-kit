import { shallowRef } from 'vue'

export const versions = shallowRef()
let loading

export function loadVersions() {
  loading ??= fetch('/command-kit/versions.json', { cache: 'no-cache' })
    .then(response => response.ok ? response.json() : null)
    .then(data => {
      versions.value = data
    })
    .catch(() => {
      // Standalone previews can run without the assembled site.
    })
}

export function switchVersion(path) {
  const relative = location.pathname.slice(import.meta.env.BASE_URL.length) || 'index.html'
  const pages = versions.value.pages[path]
  const target = new URL('/command-kit/' + path, location.origin)
  if (pages.includes(relative)) {
    if (relative !== 'index.html') {
      target.pathname += relative
    }
    target.search = location.search
    target.hash = location.hash
  }
  location.assign(target)
}
