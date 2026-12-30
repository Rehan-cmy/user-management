import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';

@Component({
  selector: 'app-unauthorized',
  standalone: true,
  imports: [RouterLink, MatButtonModule],
  template: `
    <div class="container">
      <h1>You do not have permission to open this page.</h1>
      <button mat-raised-button color="primary" routerLink="/profile">Go to Profile</button>
    </div>
  `,
  styles: ['.container { padding: 2rem; text-align: center; }']
})
export class UnauthorizedComponent {}
