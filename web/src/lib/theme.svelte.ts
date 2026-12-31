// Light unless the reader chose dark. index.html applies the choice before the first paint.
let dark = $state(document.documentElement.dataset.theme === 'dark')

export const theme = {
  get dark() { return dark },
  toggle() {
    dark = !dark
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
    try {
      localStorage.setItem('theme', dark ? 'dark' : 'light')
    } catch { /* Storage is blocked: the choice lasts until the page closes. */ }
  },
}
