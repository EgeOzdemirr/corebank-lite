# The panel's browser smoke test (week 5 K9), run by PanelBrowserE2EIT inside the end-to-end network. The image's
# Playwright version must equal @playwright/test in package.json: the image carries the browsers that version drives.
FROM mcr.microsoft.com/playwright:v1.65.2-noble
WORKDIR /browser-tests
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY playwright.config.ts ./
COPY tests tests
# The image's unprivileged user; the browser needs no root.
USER pwuser
CMD ["npx", "playwright", "test"]
