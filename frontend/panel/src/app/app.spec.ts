import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { FakeKeycloak } from './auth/testing/fake-keycloak';

async function render(keycloak: FakeKeycloak): Promise<HTMLElement> {
  TestBed.configureTestingModule({ providers: [provideRouter([]), ...keycloak.providers()] });
  const fixture = TestBed.createComponent(App);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('App shell', () => {
  it('shows the panel roles of the signed-in person and signs them out', async () => {
    const keycloak = new FakeKeycloak(['AUDIT_READ', 'uma_authorization']);
    const shell = await render(keycloak);

    expect([...shell.querySelectorAll('.roles li')].map((item) => item.textContent)).toEqual([
      'AUDIT_READ',
    ]);
    shell.querySelector('button')?.click();
    expect(keycloak.logout).toHaveBeenCalled();
  });

  it('offers only the pages the roles open', async () => {
    const shell = await render(new FakeKeycloak(['TRANSFER_REVERSE']));

    const pages = [...shell.querySelectorAll('.pages a')].map((link) => [
      link.textContent?.trim(),
      link.getAttribute('href'),
    ]);
    expect(pages).toEqual([
      ['Transfers', '/transfers'],
      ['Reversals', '/reversals'],
    ]);
  });

  it('shows no roles and no sign-out button when nobody is signed in', async () => {
    const shell = await render(new FakeKeycloak(undefined, false));

    expect(shell.querySelector('.roles')).toBeNull();
    expect(shell.querySelector('button')).toBeNull();
  });
});
