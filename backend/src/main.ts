import 'reflect-metadata';
import { NestFactory } from '@nestjs/core';
import { json, urlencoded } from 'express';
import type { Request, Response, NextFunction } from 'express';
import { AppModule } from './app.module';
import { isProductionEnv, validateProductionEnvironment } from './security.util';

async function bootstrap() {
  const envCheck = validateProductionEnvironment();
  if (!envCheck.ok) {
    console.error('FATAL: Production security configuration check failed:');
    for (const err of envCheck.errors) {
      console.error(`  - ${err}`);
    }
    process.exit(1);
  }

  const app = await NestFactory.create(AppModule);

  const expressApp = app.getHttpAdapter().getInstance();
  expressApp.disable('x-powered-by');
  app.use(json({ limit: '10mb' }));
  app.use(urlencoded({ extended: true, limit: '10mb' }));

  app.use((req: Request, res: Response, next: NextFunction) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
    res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
    if (isProductionEnv()) {
      res.setHeader('Strict-Transport-Security', 'max-age=63072000; includeSubDomains');
    }
    if (req.path.includes('/auth') || req.path.includes('/admin')) {
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Pragma', 'no-cache');
    }
    next();
  });

  const allowedOrigins = (
    process.env.CORS_ORIGIN ||
    process.env.CORS_ALLOWED_ORIGINS ||
    (isProductionEnv() ? '' : 'http://localhost:3000')
  )
    .split(',')
    .map((o) => o.trim())
    .filter(Boolean);

  app.enableCors({
    origin: (origin, callback) => {
      // Allow native Android / server-to-server clients (no Origin header) or explicitly allowed Admin Web origins
      if (!origin || allowedOrigins.includes(origin)) {
        callback(null, true);
      } else {
        callback(new Error('Origin not allowed by CORS policy'), false);
      }
    },
    credentials: true,
    allowedHeaders: ['Content-Type', 'Authorization', 'X-Requested-With'],
  });

  const port = Number(process.env.PORT || 4000);
  await app.listen(port);
  console.log(`KV WORKPLACE API v1.2.0 listening on port ${port}`);
}

bootstrap();
