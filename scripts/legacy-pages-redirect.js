// Include this on the owner site's 404 page after the project repository moves.
(() => {
  const prefix = '/command-kit/'
  if (location.pathname !== '/command-kit' && !location.pathname.startsWith(prefix)) {
    return
  }

  let page = location.pathname.slice(prefix.length)
  if (page.startsWith('javadoc/ovh/fahrenheit/commandkit/')) {
    page = '0.7.1/' + page
  }
  location.replace('/writ/' + page + location.search + location.hash)
})()
