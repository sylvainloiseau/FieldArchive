// The screenshots of the documentation: one scene per picture. To add one, add an entry here, then run
//   npm run screenshots -- <name of the scene>
//
// output   the picture, from the root of the repository
// project  the project to open, by the name that the picture shows
// size     optional, the size of the window (default: DEFAULT_WINDOW_SIZE of take-screenshots.js)
// show     brings the page to the state to photograph, as a user would do; `page` is described in take-screenshots.js.
//          The project is open already, and the picture is taken when the page is at rest.
//
// What `page` can do (a label is the text or the aria-label of a button, a tab, a link…):
//   click(label)                 clickSelector(cssSelector)
//   pointAt(label, place)        pointAtSelector(cssSelector, place)     moves the mouse there without clicking; the pointer is drawn.
//                                                                       `place`, optional: { x: 0, y: 0.5 } is the middle of the left side
//   choose(listLabel, option)    type(fieldLabel, text)                  waitForText(text)

module.exports = {
  'files-page': {
    output: 'Doc/img/FilesPage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Files');
      await page.choose('Defined folder', 'Tuwari');
      await page.click('All');
      await page.clickSelector('[title="Sessions/2014_T30/2014_T30.WAV"]');
      await page.waitForText('Event resulting in 2014_T30');
    }
  },
  'project-page': {
    output: 'Doc/img/ProjectPage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Projects');
    }
  },
  'datasource-page': {
    output: 'Doc/img/DataSourcePage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Datasources');
    }
  },
  'entities-page': {
    output: 'Doc/img/EntitiesPage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Entities');
      await page.click('Activity');
    }
  },
  'project-page-with-action': {
    output: 'Doc/img/ProjectPageWithAction.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Projects');
      await page.clickSelector('[title="Close project"]');
      await page.clickSelector('[title="Refresh the list"]'); // the row says "Active" until then
      await page.waitForText('Closed');
      await page.click('Close'); // the message "Project closed"
      // the cell of the "Actions" column is the last one of the row (one row: the script copies one project);
      // its three buttons are on the right and only show under the mouse, which stays on their left
      await page.pointAtSelector('tbody tr td:last-child', { x: 0.15, y: 0.5 });
    }
  },
  'matching-setting-page': {
    output: 'Doc/img/MatchingSettingPage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Datasources');
      await page.click('Matching settings');
    }
  },
  'matching-page': {
    output: 'Doc/img/MatchingPage.png',
    project: 'test',
    size: { width: 1280, height: 760 },
    async show(page) {
      await page.click('Datasources');
      await page.click('Data matching');
    }
  }
};
