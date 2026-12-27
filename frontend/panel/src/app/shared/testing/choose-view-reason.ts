import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ViewReason } from '../view-reason';

/** Chooses the reason a list asks for, as somebody who visits its page does (ADR-0037). */
export async function chooseViewReason<T>(
  fixture: ComponentFixture<T>,
  reason: ViewReason,
): Promise<void> {
  const view = fixture.nativeElement as HTMLElement;
  await fixture.whenStable();
  view.querySelector<HTMLButtonElement>('panel-view-reason button')?.click();
  await fixture.whenStable();
  const select = view.querySelector('panel-view-reason select') as HTMLSelectElement;
  select.value = reason;
  select.dispatchEvent(new Event('change'));
  await fixture.whenStable();
  view
    .querySelector('panel-view-reason form')
    ?.dispatchEvent(new Event('submit', { cancelable: true }));
  TestBed.tick();
}
