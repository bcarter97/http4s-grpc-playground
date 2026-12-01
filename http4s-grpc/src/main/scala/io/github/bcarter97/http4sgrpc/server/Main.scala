package io.github.bcarter97.http4sgrpc.server

import cats.effect.*
import cats.effect.syntax.all.*
import com.comcast.ip4s.{host, port}
import fs2.io.net.Network
import io.github.bcarter97.greeter.{Greeter, GreeterProto}
import io.github.bcarter97.http4sgrpc.reflection.{GrpcService, ReflectionServer}
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.server.Server

object Main extends IOApp.Simple {

  override def run: IO[Unit] = {
    val greeter = GrpcService(Greeter.toRoutes(GreeterServer[IO]), GreeterProto)
    server(greeter).useForever
  }

  private def server[F[_] : Async : Network](services: GrpcService[F]*): Resource[F, Server] =
    for {
      routes <- ReflectionServer.withReflection(services*).toResource
      server <- EmberServerBuilder
                  .default[F]
                  .withHost(host"localhost")
                  .withPort(port"4770")
                  .withHttpApp(routes.orNotFound)
                  .withHttp2
                  .build
    } yield server

}
