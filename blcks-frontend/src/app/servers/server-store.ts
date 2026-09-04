import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ServerResponse, ServersControllerService } from '../api';
import { loaded } from '../shared';

/**
 * The server behind `/servers/:id`, read once for the view shell and the tabs under it, so a tab
 * renders from what the view already holds instead of reading the same server again.
 */
@Injectable()
export class ServerStore {
  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly server = loaded<ServerResponse | null>(
    inject(ServersControllerService).getServer(this.id),
    null,
  );
}
