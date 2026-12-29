import DefaultTheme from 'vitepress/theme-without-fonts'
import legacy from '../legacy.json'
import { h, onMounted } from 'vue'
import { loadVersions } from './versions.js'
import VersionPicker from './VersionPicker.vue'
import VersionNotice from './VersionNotice.vue'
import './style.css'

export default {
  extends: DefaultTheme,
  Layout: {
    setup() {
      onMounted(loadVersions)
      return () => h(DefaultTheme.Layout, null, {
        'page-top': () => h(VersionNotice),
        'doc-before': () => h(VersionNotice)
      })
    }
  },
  enhanceApp({ app }) {
    app.component('VersionPicker', VersionPicker)
    if (import.meta.env.SSR) {
      return
    }

    function redirectBookmark() {
      const url = new URL(window.location.href)
      const key = url.hash.slice(1)
      if (url.pathname !== import.meta.env.BASE_URL && url.pathname !== import.meta.env.BASE_URL + 'index.html') {
        return
      }
      if (Object.hasOwn(legacy, key)) {
        const [page, anchor] = legacy[key].split('#')
        url.pathname = import.meta.env.BASE_URL + 'guide/' + page + '.html'
        url.hash = anchor || ''
        window.location.replace(url)
      }
    }

    window.addEventListener('hashchange', redirectBookmark)
    redirectBookmark()
  }
}
