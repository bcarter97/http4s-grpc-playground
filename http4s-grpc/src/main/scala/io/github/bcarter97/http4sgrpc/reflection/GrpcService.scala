package io.github.bcarter97.http4sgrpc.reflection

import org.http4s.HttpRoutes
import scalapb.GeneratedFileObject

final case class GrpcService[F[_]](routes: HttpRoutes[F], proto: GeneratedFileObject)
