import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ServerResponse, ServersControllerService } from '../api';
import { loaded } from '../shared';

@Injectable()
export class ServerStore {
  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly server = loaded<ServerResponse | null>(
    inject(ServersControllerService).getServer(this.id),
    null,
  );
}
