import { showStartupFailure } from './startup-failure';

describe('showStartupFailure', () => {
  beforeEach(() => vi.spyOn(console, 'error').mockImplementation(() => undefined));

  it('replaces the page with the reason, as text', () => {
    document.body.innerHTML = '<panel-root></panel-root>';

    showStartupFailure(document, new Error('<img src=x onerror=alert(1)>'));

    expect(document.querySelector('panel-root')).toBeNull();
    expect(document.querySelector('img')).toBeNull();
    expect(document.querySelector('p')?.textContent).toBe('<img src=x onerror=alert(1)>');
  });

  it('says the error is unknown when it is not an Error', () => {
    showStartupFailure(document, 'thrown string');

    expect(document.querySelector('p')?.textContent).toBe('Unknown error');
  });
});
