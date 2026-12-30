import { Directive, Input, TemplateRef, ViewContainerRef, inject, effect } from '@angular/core';
import { PermissionService } from '../services/permission.service';

// Structural directive: renders its host element only when the current user
// has at least one of the named permissions.
//
// Usage: <div *appHasPermission="'perm.key'">...</div>
//        <div *appHasPermission="['perm.a', 'perm.b']">...</div>
//
// Fail closed: an empty permission list, an unknown id, or permissions not yet
// loaded all result in the element NOT being shown.
@Directive({
  selector: '[appHasPermission]',
  standalone: true
})
export class HasPermissionDirective {
  private readonly templateRef = inject(TemplateRef);
  private readonly viewContainer = inject(ViewContainerRef);
  private readonly perms = inject(PermissionService);

  private list: string[] = [];

  @Input() set appHasPermission(value: string | string[]) {
    this.list = Array.isArray(value) ? value : [value];
    this.update();
  }

  constructor() {
    // Re-evaluate whenever the permission signals change.
    // Reading the signals inside the effect makes Angular track them.
    effect(() => {
      this.perms.isLoaded();
      this.perms.hasAny(this.list);
      this.update();
    });
  }

  update(): void {
    this.viewContainer.clear();
    if (this.list.length > 0 && this.perms.hasAny(this.list)) {
      this.viewContainer.createEmbeddedView(this.templateRef);
    }
  }
}
