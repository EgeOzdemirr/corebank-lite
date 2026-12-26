import { computed, inject, Injectable } from '@angular/core';
import { StaffSession } from '../auth/staff-session';

/** What the signed-in person may be offered on the AML pages. The service decides again on every call. */
@Injectable({ providedIn: 'root' })
export class AmlStaff {
  private readonly session = inject(StaffSession);

  readonly isAnalyst = computed(() => this.session.roles().includes('AML_ANALYST'));
  readonly isSupervisor = computed(() => this.session.roles().includes('AML_SUPERVISOR'));

  isMe(staffId: string | null): boolean {
    return this.session.isMe(staffId);
  }

  label(staffId: string | null): string {
    return this.session.label(staffId);
  }
}
