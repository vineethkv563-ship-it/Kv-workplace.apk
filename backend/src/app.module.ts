import { Module } from '@nestjs/common';
import { OfficeOsController } from './office-os.controller';

@Module({
  controllers: [OfficeOsController],
})
export class AppModule {}
