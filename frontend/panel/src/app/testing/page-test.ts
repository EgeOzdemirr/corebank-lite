import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { FakeKeycloak } from '../auth/testing/fake-keycloak';
import { chooseViewReason } from '../shared/testing/choose-view-reason';

/** A page with fake services: opened with its inputs, read by its text, used through its buttons. */
export class PageTest<T> {
  readonly http: HttpTestingController;
  readonly fixture: ComponentFixture<T>;
  readonly router: Router;

  constructor(page: Type<T>, roles: string[], inputs: Record<string, string>) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        ...new FakeKeycloak(roles).providers(),
      ],
    });
    this.http = TestBed.inject(HttpTestingController);
    this.router = TestBed.inject(Router);
    this.fixture = TestBed.createComponent(page);
    this.show(inputs);
  }

  get element(): HTMLElement {
    return this.fixture.nativeElement as HTMLElement;
  }

  get text(): string {
    return (this.element.textContent ?? '').replace(/\s+/g, ' ');
  }

  show(inputs: Record<string, string>): void {
    for (const [name, value] of Object.entries(inputs)) {
      this.fixture.componentRef.setInput(name, value);
    }
    TestBed.tick();
  }

  /** Says why they look, on a page that asks for it. */
  async lookFor(reason: string): Promise<this> {
    await chooseViewReason(this.fixture, reason);
    return this;
  }

  /** Waits for the read of an address, which a page sends again after each action, and answers it. */
  async answer(url: string, body: object | Blob): Promise<TestRequest> {
    const request = await this.answerFirst(url, body);
    await this.fixture.whenStable();
    return request;
  }

  /** The same, without waiting for the page to settle: it still waits for another answer. */
  async answerFirst(url: string, body: object | Blob): Promise<TestRequest> {
    const request = await vi.waitFor(() => {
      TestBed.tick();
      return this.http.expectOne((sent) => sent.method === 'GET' && sent.url === url);
    });
    request.flush(body);
    return request;
  }

  async fail(url: string, status: number, errorCode = 'X'): Promise<void> {
    this.http
      .expectOne((sent) => sent.url === url)
      .flush({ errorCode }, { status, statusText: 'refused' });
    await this.fixture.whenStable();
  }

  posted(url: string): TestRequest {
    return this.http.expectOne({ method: 'POST', url });
  }

  buttons(): string[] {
    return [...this.element.querySelectorAll('button')].map((button) => label(button));
  }

  /** @param settles false when the click starts a read that the test answers next */
  async click(name: string, settles = true): Promise<void> {
    const found = [...this.element.querySelectorAll('button')].find(
      (button) => label(button) === name,
    );
    expect(found, `button "${name}" among ${this.buttons().join(', ')}`).toBeDefined();
    expect(found?.disabled, `button "${name}" is enabled`).toBe(false);
    found?.click();
    if (settles) {
      await this.fixture.whenStable();
    }
  }

  async choose(reason: string): Promise<void> {
    await this.set<HTMLSelectElement>('form select', reason, 'change');
  }

  async type(note: string): Promise<void> {
    await this.set<HTMLTextAreaElement>('form textarea', note, 'input');
  }

  async set<E extends HTMLSelectElement | HTMLTextAreaElement | HTMLInputElement>(
    selector: string,
    value: string,
    event: string,
  ): Promise<void> {
    const field = this.element.querySelector<E>(selector);
    expect(field, selector).not.toBeNull();
    if (field) {
      field.value = value;
      field.dispatchEvent(new Event(event));
    }
    await this.fixture.whenStable();
  }
}

function label(button: HTMLButtonElement): string {
  return button.textContent?.trim() ?? '';
}
