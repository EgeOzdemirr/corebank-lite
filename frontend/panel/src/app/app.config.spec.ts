import { HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { provideGatewayBearerToken } from './app.config';
import { FakeKeycloak } from './auth/testing/fake-keycloak';

describe('gateway bearer token', () => {
  async function headerFor(url: string, keycloak?: FakeKeycloak): Promise<string | null> {
    TestBed.configureTestingModule({
      providers: [
        ...(keycloak ?? new FakeKeycloak(['AUDIT_READ'])).providers(),
        provideGatewayBearerToken(),
        provideHttpClientTesting(),
      ],
    });
    const response = firstValueFrom(TestBed.inject(HttpClient).get(url));
    // The interceptor sends the request only after the token refresh, so the request appears a little later.
    const request = await vi.waitFor(() => TestBed.inject(HttpTestingController).expectOne(url));
    request.flush({});
    await response;
    return request.request.headers.get('Authorization');
  }

  it.each(['/api/v1/accounts', '/audit/records'])(
    'goes with calls to the gateway path %s',
    async (url) => {
      expect(await headerFor(url)).toBe('Bearer access-token');
    },
  );

  it('is refreshed first when it is about to expire', async () => {
    const keycloak = new FakeKeycloak(['AUDIT_READ']);

    await headerFor('/api/v1/transfers', keycloak);

    expect(keycloak.updateToken).toHaveBeenCalled();
  });

  it.each(['/config.json', 'https://elsewhere.example/api/v1/accounts', '/apis/other'])(
    'never goes to %s',
    async (url) => {
      expect(await headerFor(url)).toBeNull();
    },
  );
});
