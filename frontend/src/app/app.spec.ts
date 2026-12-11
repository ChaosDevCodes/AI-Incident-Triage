import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([])],
    }).compileComponents();
  });

  it('shows the product name and navigation to the list, the new-incident form and the import, insights and accuracy pages', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('header .brand')?.textContent).toContain('Incident Triage');
    const links = Array.from(el.querySelectorAll('header nav a')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/incidents', '/incidents/new', '/incidents/import', '/insights', '/accuracy']);
  });
});
