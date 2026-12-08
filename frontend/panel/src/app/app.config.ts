import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  EnvironmentProviders,
  provideBrowserGlobalErrorListeners,
  Provider,
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import {
  AutoRefreshTokenService,
  createInterceptorCondition,
  INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG,
  IncludeBearerTokenCondition,
  includeBearerTokenInterceptor,
  provideKeycloak,
  UserActivityService,
  withAutoRefreshToken,
} from 'keycloak-angular';
import { routes } from './app.routes';
import { PanelConfig } from './config/panel-config';

/**
 * The gateway's paths, which the panel's own server forwards to the gateway (ADR-0022). Relative and anchored: the
 * token goes to the panel's own origin only, never to an address that merely contains these paths.
 */
export const GATEWAY_PATHS = /^\/(api|audit)\//;

/** Signs out after as long without activity as the realm keeps an idle session (30 minutes, ADR-0012). */
export const SIGN_OUT_AFTER_INACTIVITY_MS = 30 * 60 * 1000;

export function createAppConfig(panel: PanelConfig): ApplicationConfig {
  return {
    providers: [
      provideBrowserGlobalErrorListeners(),
      provideKeycloak({
        config: { url: panel.keycloakUrl, realm: panel.realm, clientId: panel.clientId },
        // Authorization code with PKCE S256 (ADR-0020); keycloak-js keeps the tokens in memory only. No login iframe:
        // it needs third-party cookies, and the panel refreshes its tokens itself.
        initOptions: { onLoad: 'login-required', pkceMethod: 'S256', checkLoginIframe: false },
        features: [
          withAutoRefreshToken({
            sessionTimeout: SIGN_OUT_AFTER_INACTIVITY_MS,
            onInactivityTimeout: 'logout',
          }),
        ],
        providers: [AutoRefreshTokenService, UserActivityService],
      }),
      provideGatewayBearerToken(),
      provideRouter(routes, withComponentInputBinding()),
    ],
  };
}

/** An HTTP client that sends the access token, refreshed first when it is about to expire, with gateway calls only. */
export function provideGatewayBearerToken(): (Provider | EnvironmentProviders)[] {
  return [
    {
      provide: INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG,
      useValue: [
        createInterceptorCondition<IncludeBearerTokenCondition>({ urlPattern: GATEWAY_PATHS }),
      ],
    },
    provideHttpClient(withInterceptors([includeBearerTokenInterceptor])),
  ];
}
