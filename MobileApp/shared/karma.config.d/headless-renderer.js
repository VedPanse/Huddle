// Compose's public runtime bootstrap creates a WebGL context. Give the opt-in browser tests a
// software renderer rather than Karma's built-in ChromeHeadless launcher, which disables the GPU.
config.customLaunchers = Object.assign({}, config.customLaunchers, {
    HuddleChromeHeadless: {
        base: 'Chrome',
        flags: [
            '--headless=new',
            '--use-gl=angle',
            '--use-angle=swiftshader',
            '--enable-unsafe-swiftshader',
        ],
    },
});
config.browsers = ['HuddleChromeHeadless'];
