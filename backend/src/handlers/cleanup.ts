import { LastPulseService } from '../domain/service.js';
import { DynamoDbMissionRepository } from '../store/dynamoRepository.js';

let cachedService: LastPulseService | undefined;

function getService(): LastPulseService {
  if (!cachedService) {
    const tableName = process.env.TABLE_NAME;
    if (!tableName) {
      throw new Error('TABLE_NAME environment variable is required');
    }
    cachedService = new LastPulseService({
      repo: new DynamoDbMissionRepository(tableName)
    });
  }
  return cachedService;
}

export async function handler(): Promise<{ processed: number; completed: number; failed: number }> {
  const result = await getService().runCleanupTick(10);
  console.log(JSON.stringify({ event: 'cleanup_tick', ...result }));
  if (result.failed > 0) {
    throw new Error(`Cleanup tick had ${result.failed} failed job(s)`);
  }
  return result;
}
