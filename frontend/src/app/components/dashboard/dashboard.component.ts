import { AfterViewInit, Component, DestroyRef, ElementRef, OnDestroy, OnInit, ViewChild, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { HasPermissionDirective } from '../../core/has-permission.directive';
import { Chart, registerables } from 'chart.js';

Chart.register(...registerables);

Chart.defaults.color = '#8ea0c0';
Chart.defaults.borderColor = 'rgba(255,255,255,0.08)';
Chart.defaults.font.family = 'Inter';

const API = 'http://localhost:8090/api/dashboard';

interface Stats {
  total: number;
  hits: number;
  misses: number;
  responseTimesMs: number[];
}

interface UsersSummary {
  byRole: Record<string, number>;
  enabled: number;
  disabled: number;
  total: number;
}

interface RedisInfo {
  hits: number;
  misses: number;
  hitRatePercent: number;
  memory: string;
  keys: number;
}

@Component({
  imports: [HasPermissionDirective],
  selector: 'app-dashboard',
  standalone: true,
  template: `
    <div class="app-page">
      <h1 class="dash-title">Cache Dashboard</h1>
      <p class="dash-sub">Live cache and user statistics</p>

      <div class="kpi-grid">
        <div class="kpi"><div class="label">Total</div><div class="value">{{ stats.total }}</div></div>
        <div class="kpi"><div class="label">Hits</div><div class="value">{{ stats.hits }}</div></div>
        <div class="kpi"><div class="label">Misses</div><div class="value">{{ stats.misses }}</div></div>
        @if (summary) { <div class="kpi"><div class="label">Total users</div><div class="value">{{ summary.total }}</div></div> }
        @if (redis) {
          <div class="kpi"><div class="label">Hit rate %</div><div class="value">{{ redis.hitRatePercent }}</div></div>
          <div class="kpi"><div class="label">Memory used</div><div class="value">{{ redis.memory }}</div></div>
          <div class="kpi"><div class="label">Cached keys</div><div class="value">{{ redis.keys }}</div></div>
        }
      </div>

      <div class="toolbar-row">
        <button mat-raised-button color="primary" (click)="loadProduct()">Load product</button>
        <button mat-raised-button color="primary" *appHasPermission="'usermgmt.dashboard.clear-cache'" (click)="clearCache()">Clear cache</button>
        @if (error) { <span class="error">{{ error }}</span> }
      </div>

      <div class="chart-grid">
        <div class="chart-card"><h3>Hits vs misses</h3><div class="chart-box"><canvas #pieCanvas></canvas></div></div>
        <div class="chart-card"><h3>Response time</h3><div class="chart-box"><canvas #lineCanvas></canvas></div></div>
        <div class="chart-card"><h3>Users by role</h3><div class="chart-box"><canvas #doughnutCanvas></canvas></div></div>
        <div class="chart-card"><h3>Enabled vs disabled</h3><div class="chart-box"><canvas #barCanvas></canvas></div></div>
        <div class="chart-card"><h3>Redis hit rate</h3><div class="chart-box"><canvas #hitRateCanvas></canvas></div></div>
      </div>
    </div>
  `,
  styles: [
    `
      .dash-title { font-size: 1.75rem; margin-bottom: 0.25rem; font-family: 'Orbitron', sans-serif; }
      .dash-sub { color: var(--muted, #8fa3bf); margin-top: 0; margin-bottom: 1.5rem; font-size: 0.95rem; }
      .kpi-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 1rem; margin-bottom: 1.5rem; }
      .kpi {
        background: var(--glass, rgba(255,255,255,0.06));
        backdrop-filter: blur(12px);
        border: 1px solid var(--border, rgba(0,229,255,0.25));
        border-radius: 16px;
        padding: 1.25rem;
        display: flex;
        flex-direction: column;
        box-shadow: 0 0 24px rgba(0,229,255,0.08);
      }
      .label { font-size: 0.8rem; color: var(--muted, #8fa3bf); text-transform: uppercase; letter-spacing: 0.5px; }
      .value { font-size: 1.8rem; font-weight: 600; color: var(--text, #e6edf7); margin-top: 0.25rem; }
      .toolbar-row { margin: 1.5rem 0; display: flex; gap: 0.75rem; align-items: center; flex-wrap: wrap; }
      .error { color: #ff3d94; font-size: 0.85rem; }
      .chart-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 1.5rem; }
      .chart-card {
        background: var(--glass, rgba(255,255,255,0.06));
        backdrop-filter: blur(12px);
        border: 1px solid var(--border, rgba(0,229,255,0.25));
        border-radius: 16px;
        padding: 1.25rem;
        box-shadow: 0 0 24px rgba(0,229,255,0.08);
      }
      .chart-card h3 { font-size: 1rem; margin-top: 0; margin-bottom: 1rem; color: var(--text, #e6edf7); font-family: 'Orbitron', sans-serif; }
      .chart-box { position: relative; height: 220px; width: 100%; }
    `,
  ],
})
export class DashboardComponent implements OnInit, AfterViewInit, OnDestroy {
  private http = inject(HttpClient);
  private destroyRef = inject(DestroyRef);

  @ViewChild('pieCanvas') pieCanvas!: ElementRef<HTMLCanvasElement>;
  @ViewChild('lineCanvas') lineCanvas!: ElementRef<HTMLCanvasElement>;
  @ViewChild('doughnutCanvas') doughnutCanvas!: ElementRef<HTMLCanvasElement>;
  @ViewChild('barCanvas') barCanvas!: ElementRef<HTMLCanvasElement>;
  @ViewChild('hitRateCanvas') hitRateCanvas!: ElementRef<HTMLCanvasElement>;

  stats: Stats = { total: 0, hits: 0, misses: 0, responseTimesMs: [] };
  summary?: UsersSummary;
  redis?: RedisInfo;
  error = '';

  private pie?: Chart<'pie'>;
  private line?: Chart<'line'>;
  private doughnut?: Chart<'doughnut'>;
  private bar?: Chart<'bar'>;
  private hitRate?: Chart<'line'>;
  hitRateHistory: number[] = [];
  private readonly roles = ['ADMIN', 'EMPLOYER', 'USER'];

  ngOnInit() {
    const timer = setInterval(() => this.refresh(), 2000);
    this.destroyRef.onDestroy(() => clearInterval(timer));
    this.refresh();
    this.loadUsersSummary();

    const redisTimer = setInterval(() => this.loadRedisInfo(), 5000);
    this.destroyRef.onDestroy(() => clearInterval(redisTimer));
    this.loadRedisInfo();
  }

  ngAfterViewInit() {
    this.pie = new Chart(this.pieCanvas.nativeElement, {
      type: 'pie',
      data: {
        labels: ['Hits', 'Misses'],
        datasets: [{ data: [this.stats.hits, this.stats.misses], backgroundColor: ['#00e676', '#ff3d94'], borderWidth: 0 }],
      },
      options: { responsive: true, maintainAspectRatio: false },
    });

    this.line = new Chart(this.lineCanvas.nativeElement, {
      type: 'line',
      data: {
        labels: this.stats.responseTimesMs.map((_, i) => String(i + 1)),
        datasets: [{ label: 'Response time (ms)', data: [], borderColor: '#00e5ff', fill: true, backgroundColor: 'rgba(0,229,255,0.15)', tension: 0.35 }],
      },
      options: { responsive: true, maintainAspectRatio: false },
    });

    this.doughnut = new Chart(this.doughnutCanvas.nativeElement, {
      type: 'doughnut',
      data: {
        labels: this.roles,
        datasets: [{
          label: 'Users',
          data: this.roles.map((r) => this.summary?.byRole[r] ?? 0),
          backgroundColor: ['#8b5cf6', '#00e5ff', '#ff3d94'],
          borderWidth: 0,
        }],
      },
      options: { responsive: true, maintainAspectRatio: false },
    });

    this.bar = new Chart(this.barCanvas.nativeElement, {
      type: 'bar',
      data: {
        labels: ['Enabled', 'Disabled'],
        datasets: [{
          label: 'Users',
          data: [this.summary?.enabled ?? 0, this.summary?.disabled ?? 0],
          backgroundColor: ['#00e5ff', '#ff3d94'],
        }],
      },
      options: { responsive: true, maintainAspectRatio: false },
    });

    this.hitRate = new Chart(this.hitRateCanvas.nativeElement, {
      type: 'line',
      data: {
        labels: this.hitRateHistory.map((_, i) => String(i + 1)),
        datasets: [{
          label: 'Redis hit rate (%)',
          data: [...this.hitRateHistory],
          borderColor: '#00e676',
          fill: false,
        }],
      },
      options: { responsive: true, maintainAspectRatio: false, scales: { y: { min: 0, max: 100 } } },
    });
  }

  ngOnDestroy() {
    this.pie?.destroy();
    this.line?.destroy();
    this.doughnut?.destroy();
    this.bar?.destroy();
    this.hitRate?.destroy();
  }

  refresh() {
    this.http.get<Stats>(`${API}/stats`).subscribe({
      next: (s) => {
        this.stats = s;
        if (this.pie) {
          this.pie.data.datasets[0].data = [s.hits, s.misses];
          this.pie.update();
        }
        if (this.line) {
          this.line.data.labels = s.responseTimesMs.map((_, i) => String(i + 1));
          this.line.data.datasets[0].data = [...s.responseTimesMs];
          this.line.update();
        }
        this.error = '';
      },
      error: () => (this.error = 'cannot reach backend on :8090'),
    });
  }

  loadUsersSummary() {
    this.http.get<UsersSummary>(`${API}/users-summary`).subscribe({
      next: (s) => {
        this.summary = s;
        if (this.doughnut) {
          this.doughnut.data.datasets[0].data = this.roles.map((r) => s.byRole[r] ?? 0);
          this.doughnut.update();
        }
        if (this.bar) {
          this.bar.data.datasets[0].data = [s.enabled, s.disabled];
          this.bar.update();
        }
      },
      error: () => (this.error = 'cannot load users summary'),
    });
  }

  loadRedisInfo() {
    this.http.get<RedisInfo>(`${API}/redis-info`).subscribe({
      next: (r) => {
        this.redis = r;
        this.hitRateHistory = [...this.hitRateHistory, r.hitRatePercent].slice(-20);
        if (this.hitRate) {
          this.hitRate.data.labels = this.hitRateHistory.map((_, i) => String(i + 1));
          this.hitRate.data.datasets[0].data = [...this.hitRateHistory];
          this.hitRate.update();
        }
      },
      error: () => (this.error = 'cannot load redis info'),
    });
  }

  loadProduct() {
    const id = Math.floor(Math.random() * 5) + 1;
    this.http.get(`${API}/product/${id}`).subscribe();
  }

  clearCache() {
    this.http.delete(`${API}/cache`).subscribe();
  }
}
