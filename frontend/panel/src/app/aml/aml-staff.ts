import { computed, inject, Injectable } from '@angular/core';
import { StaffSession } from '../auth/staff-session';

/** What the signed-in person may be offered on the AML pages. The service decides again on every call. */
@Injectable({ providedIn: 'root' })
export class AmlStaff {
  private readonly session = inject(StaffSession);

  readonly isAnalyst = computed(() => this.session.roles().includes('AML_ANALYST'));
  readonly isSupervisor = computed(() => this.session.roles().includes('AML_SUPERVISOR'));

  isMe(staffId: string | null): boolean {
    return staffId !== null && staffId === this.session.userId();
  }

  /** Staff are shown by id, as the service records them; names are not looked up. */
  label(staffId: string | null): string {
    if (staffId === null) {
      return '-';
    }
    return this.isMe(staffId) ? 'you' : staffId;
  }
}
