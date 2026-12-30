import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { ProfileSubmenuComponent } from '../profile-submenu/profile-submenu.component';

@Component({
  selector: 'app-section-placeholder',
  standalone: true,
  imports: [ProfileSubmenuComponent],
  template: `
    @if (route.snapshot.data['profileMenu']) {
      <app-profile-submenu />
    }
    <div class="app-card">
      <h2>{{ route.snapshot.data['title'] }}</h2>
      <p>This section is coming soon.</p>
    </div>
  `
})
export class SectionPlaceholderComponent {
  public route = inject(ActivatedRoute);
}
