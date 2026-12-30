import { Injectable } from '@angular/core';
import Keycloak from 'keycloak-js';

@Injectable({ providedIn: 'root' })
export class KeycloakService {
  private keycloak: Keycloak | null = null;

  async init(): Promise<boolean> {
    this.keycloak = new Keycloak({
      url: 'http://localhost:8080',
      realm: 'user-management',
      clientId: 'angular-frontend'
    });

    try {
      return await this.keycloak.init({
        onLoad: 'check-sso',
        silentCheckSsoRedirectUri: window.location.origin + '/assets/silent-check-sso.html'
      });
    } catch (err) {
      console.error('Keycloak init failed', err);
      return false;
    }
  }

  login() { this.keycloak?.login(); }
  logout() { this.keycloak?.logout({ redirectUri: window.location.origin }); }

  // Role + company are stashed in sessionStorage so UserService can read them
  // on the first /users/me call after the Keycloak registration redirect.
  register(data: { role: string; companyName: string }) {
    sessionStorage.setItem('pending_registration', JSON.stringify(data));
    this.keycloak?.login({ action: 'register' });
  }

  takePendingRegistration(): { role: string; companyName: string } | null {
    const raw = sessionStorage.getItem('pending_registration');
    sessionStorage.removeItem('pending_registration');
    return raw ? JSON.parse(raw) : null;
  }
  isLoggedIn(): boolean { return !!this.keycloak?.authenticated; }
  getToken(): string | undefined { return this.keycloak?.token; }

  refreshToken(): Promise<boolean> {
    if (!this.keycloak) return Promise.resolve(false);
    return this.keycloak.updateToken(30);
  }
  
  hasRole(role: string): boolean {
    return this.keycloak?.hasRealmRole(role) || false;
  }
}
