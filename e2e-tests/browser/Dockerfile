# The panel's browser tests, run by PanelBrowserE2EIT and AmlCaseBrowserE2EIT inside the end-to-end network. The image's
# Playwright version must equal @playwright/test in package.json: the image carries the browsers that version drives.
FROM mcr.microsoft.com/playwright:v1.65.2-noble
WORKDIR /browser-tests
COPY package.json package-lock.json ./
# No dependency's install script runs; nothing here needs one (CI job "Panel (Angular)" says which packages have one).
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY playwright.config.ts ./
COPY tests tests
# The README's demo GIF (scripts/demo-gif.sh); only its own config reads it, never the end-to-end run.
COPY demo.config.ts ./
COPY demo demo
# The image's unprivileged user; the browser needs no root.
USER pwuser
CMD ["npx", "playwright", "test"]
