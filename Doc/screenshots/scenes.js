// The screenshots of the documentation: one scene per picture. To add one, add an entry here, then run
//   npm run screenshots -- <name of the scene>
//
// output   the picture, from the root of the repository
// project  the project to open, by the name that the picture shows
// size     optional, the size of the window (default: DEFAULT_WINDOW_SIZE of take-screenshots.js)
// show     brings the page to the state to photograph, as a user would do; `page` is described in take-screenshots.js.
//          The project is open already, and the picture is taken when the page is at rest.

module.exports = {
  'files-page': {
    output: 'Doc/img/Files.png',
    project: 'Demo',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Files');
      await page.choose('Defined folder', 'Tuwari');
      await page.click('All');
      await page.clickSelector('[title="Sessions/2014_T30/2014_T30.WAV"]');
      await page.waitForText('Event resulting in 2014_T30');
    }
  }
};
