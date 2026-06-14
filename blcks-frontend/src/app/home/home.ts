import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { InfoControllerService } from '../api';
import { Auth } from '../auth/auth';

@Component({
  selector: 'app-home',
  imports: [RouterLink],
  templateUrl: './home.html',
  styleUrl: './home.css',
})
export class Home {
  private readonly infoService = inject(InfoControllerService);
  protected readonly auth = inject(Auth);

  protected readonly greeting = toSignal(
    this.infoService.getInfo().pipe(map((info) => info.greeting)),
  );
}
