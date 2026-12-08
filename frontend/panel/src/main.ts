import { bootstrapApplication } from '@angular/platform-browser';
import { App } from './app/app';
import { createAppConfig } from './app/app.config';
import { loadPanelConfig } from './app/config/panel-config';
import { showStartupFailure } from './app/startup-failure';

loadPanelConfig((path, init) => fetch(path, init))
  .then((panel) => bootstrapApplication(App, createAppConfig(panel)))
  .catch((error: unknown) => showStartupFailure(document, error));
