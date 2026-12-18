import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  stages: [
    { duration: '60s', target: 5 },
    { duration: '120s', target: 5 },
    { duration: '30s', target: 20 },
    { duration: '60s', target: 20 },
    { duration: '60s', target: 5 },
    { duration: '60s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<2000'],
    checks: ['rate>0.95'],
  },
  discardResponseBodies: false,
};

const BASE_URL = __ENV.BASE_URL || 'http://api.finops.svc.cluster.local:8080';

export default function () {
  const response = http.get(`${BASE_URL}/api/queue/stats`, {
    timeout: '5s',
    tags: { endpoint: 'queue-stats' },
  });

  check(response, {
    'HTTP status is 200': (r) => r.status === 200,
    'Queue stats response is valid': (r) => {
      if (r.status !== 200) return false;
      try {
        const body = r.json();
        return (
          typeof body.queueLength === 'number' &&
          typeof body.processingCount === 'number'
        );
      } catch (_) {
        return false;
      }
    },
  });

  sleep(1);
}
