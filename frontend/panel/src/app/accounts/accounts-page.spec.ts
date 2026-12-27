import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Account, AccountPage } from './account';
import { AccountsPage } from './accounts-page';

const ACCOUNT: Account = {
  accountId: '6f1d2c4e-0000-4000-8000-000000000001',
  iban: 'TR330009999000000000000001',
  accountType: 'CUSTOMER',
  status: 'ACTIVE',
  holderName: 'Ayşe Yılmaz',
  customerId: '6f1d2c4e-0000-4000-8000-0000000000c1',
  balance: { amount: '12500.50', currency: 'TRY' },
  openedAt: '2026-12-08T09:30:00Z',
};

function page(accounts: Account[], pageNumber = 0, totalAccounts = accounts.length): AccountPage {
  return { accounts, page: pageNumber, size: 20, totalAccounts };
}

describe('AccountsPage', () => {
  let fixture: ComponentFixture<AccountsPage>;
  let http: HttpTestingController;

  async function visit(pageParameter?: string): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AccountsPage);
    fixture.componentRef.setInput('page', pageParameter);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  /** Chooses the reason the page asks for, as somebody who visits it does. */
  async function open(pageParameter?: string, reason = 'CUSTOMER_REQUEST'): Promise<void> {
    const view = await visit(pageParameter);
    view.querySelector<HTMLButtonElement>('panel-reason-form button')?.click();
    await fixture.whenStable();
    const select = view.querySelector('panel-reason-form select') as HTMLSelectElement;
    select.value = reason;
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    view
      .querySelector('panel-reason-form form')
      ?.dispatchEvent(new Event('submit', { cancelable: true }));
    TestBed.tick();
  }

  async function answer(body: AccountPage | { status: number }): Promise<HTMLElement> {
    const request = http.expectOne((sent) => sent.url === '/api/v1/accounts');
    if ('status' in body) {
      request.flush(null, { status: body.status, statusText: 'Error' });
    } else {
      request.flush(body);
    }
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  it('lists nothing before a reason is chosen', async () => {
    const view = await visit();

    http.expectNone((sent) => sent.url === '/api/v1/accounts');
    expect(view.querySelector('table')).toBeNull();
    expect(view.textContent).toContain('List the accounts');
  });

  it('sends the reason with every page, and says that it is recorded', async () => {
    await open(undefined, 'COMPLAINT');
    const view = await answer(page([ACCOUNT], 0, 21));
    fixture.componentRef.setInput('page', '1');
    TestBed.tick();

    const second = http.expectOne((sent) => sent.url === '/api/v1/accounts');
    expect(second.request.params.get('page')).toBe('1');
    expect(second.request.params.get('reason')).toBe('COMPLAINT');
    second.flush(page([], 1, 21));
    expect(view.textContent).toContain('Viewed for COMPLAINT; every page is recorded');
  });

  it('asks the gateway for the first page of 20', async () => {
    await open();

    const request = http.expectOne((sent) => sent.url === '/api/v1/accounts');
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.get('size')).toBe('20');
    request.flush(page([]));
  });

  it('asks for the page in the address', async () => {
    await open('3');

    const request = http.expectOne((sent) => sent.url === '/api/v1/accounts');
    expect(request.request.params.get('page')).toBe('3');
    request.flush(page([], 3, 61));
  });

  it('shows each account with its exact balance', async () => {
    await open();

    const view = await answer(page([ACCOUNT]));

    const cells = [...view.querySelectorAll('tbody td')].map((cell) => cell.textContent?.trim());
    expect(cells.slice(0, 5)).toEqual([
      'TR330009999000000000000001',
      'Ayşe Yılmaz',
      'CUSTOMER',
      'ACTIVE',
      '12,500.50 TRY',
    ]);
    expect(view.textContent).toContain('Page 1 of 1 (1 in all)');
  });

  it('says so when the page is empty', async () => {
    await open();

    const view = await answer(page([]));

    expect(view.querySelector('table')).toBeNull();
    expect(view.textContent).toContain('No accounts on this page.');
  });

  it('explains a refusal instead of showing a list', async () => {
    await open();

    const view = await answer({ status: 403 });

    expect(view.querySelector('[role=alert]')?.textContent).toBe(
      'Your roles do not allow this list.',
    );
    expect(view.querySelector('table')).toBeNull();
  });
});
