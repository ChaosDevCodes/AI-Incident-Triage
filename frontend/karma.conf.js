// Karma configuration for `ng test`. It is the standard Angular + Jasmine setup, plus a headless Chrome launcher that
// works on CI runners: a container or VM often cannot use Chrome's sandbox, so CI runs it with --no-sandbox.
module.exports = function (config) {
  config.set({
    basePath: '',
    frameworks: ['jasmine'],
    plugins: [
      require('karma-jasmine'),
      require('karma-chrome-launcher'),
      require('karma-jasmine-html-reporter'),
      require('karma-coverage'),
    ],
    client: { clearContext: false },
    reporters: ['progress'],
    browsers: ['Chrome'],
    customLaunchers: {
      ChromeHeadlessCI: { base: 'ChromeHeadless', flags: ['--no-sandbox'] },
    },
  });
};
