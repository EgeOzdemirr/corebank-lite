import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FakeKeycloak } from '../auth/testing/fake-keycloak';
import { HomePage } from './home-page';
import { NoAccessPage } from './no-access-page';

async function render(page: Type<unknown>, keycloak: FakeKeycloak): Promise<HTMLElement> {
  TestBed.configureTestingModule({ providers: keycloak.providers() });
  const fixture = TestBed.createComponent(page);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('HomePage', () => {
  it('lists each panel role of the signed-in person with what it allows', async () => {
    const page = await render(
      HomePage,
      new FakeKeycloak(['AUDIT_READ', 'TRANSFER_APPROVE', 'offline_access']),
    );

    const roles = [...page.querySelectorAll('dt')].map((term) => term.textContent?.trim());
    expect(roles).toEqual(['TRANSFER_APPROVE', 'AUDIT_READ']);
    expect(page.querySelector('dd')?.textContent).toContain('Approve or reject transfers');
  });
});

describe('NoAccessPage', () => {
  it('tells a signed-in person they lack the role, without a sign-in button', async () => {
    const page = await render(NoAccessPage, new FakeKeycloak(['TRANSFER_APPROVE']));

    expect(page.querySelector('h1')?.textContent).toBe('No access');
    expect(page.querySelector('button')).toBeNull();
  });

  it('offers to sign in again when the sign-in did not complete', async () => {
    const keycloak = new FakeKeycloak(undefined, false);
    const page = await render(NoAccessPage, keycloak);

    page.querySelector('button')?.click();

    expect(page.querySelector('h1')?.textContent).toBe('Not signed in');
    expect(keycloak.login).toHaveBeenCalled();
  });
});
