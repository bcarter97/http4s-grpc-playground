package io.github.bcarter97.http4sgrpc.reflection

import cats.MonadThrow
import cats.effect.Temporal
import cats.syntax.all.*
import com.google.protobuf.ByteString
import fs2.Stream
import io.grpc.reflection.v1.reflection.*
import io.grpc.reflection.v1.reflection.ServerReflectionRequest.MessageRequest
import io.grpc.reflection.v1.reflection.ServerReflectionResponse.MessageResponse
import org.http4s.grpc.GrpcStatusCode
import org.http4s.{Headers, HttpRoutes}
import scalapb.GeneratedFileObject

/** @see
  *   https://github.com/grpc/grpc-java/blob/master/services/src/main/java/io/grpc/protobuf/services/ProtoReflectionServiceV1.java
  */
object ReflectionServer {

  def apply[F[_] : MonadThrow](files: GeneratedFileObject*): F[ServerReflection[F]] =
    ReflectionIndex(ReflectionProto :: files.toList)
      .liftTo[F]
      .map(index =>
        new ServerReflection[F] {
          override def serverReflectionInfo(
              requests: Stream[F, ServerReflectionRequest],
              ctx: Headers
          ): Stream[F, ServerReflectionResponse] =
            requests.map(request =>
              ServerReflectionResponse(
                validHost = request.host,
                originalRequest = request.some,
                messageResponse = respond(index, request.messageRequest)
              )
            )
        }
      )

  def routes[F[_] : Temporal](files: GeneratedFileObject*): F[HttpRoutes[F]] =
    ReflectionServer[F](files*).map(ServerReflection.toRoutes(_))

  def withReflection[F[_] : Temporal](services: GrpcService[F]*): F[HttpRoutes[F]] =
    routes[F](services.map(_.proto)*).map(services.foldLeft(_)(_ <+> _.routes))

  private def respond(index: ReflectionIndex, request: MessageRequest): MessageResponse =
    request match {
      case MessageRequest.ListServices(_)                => listServices(index.services)
      case MessageRequest.FileByFilename(name)           => descriptors(index.fileByName(name), s"File not found: $name")
      case MessageRequest.FileContainingSymbol(symbol)   =>
        descriptors(index.fileContainingSymbol(symbol), s"Symbol not found: $symbol")
      case MessageRequest.FileContainingExtension(ext)   =>
        descriptors(
          index.fileContainingExtension(ext.containingType, ext.extensionNumber),
          s"Extension not found: ${ext.containingType}(${ext.extensionNumber})"
        )
      case MessageRequest.AllExtensionNumbersOfType(tpe) =>
        index
          .extensionNumbers(tpe)
          .fold(error(GrpcStatusCode.NotFound, s"Type not found: $tpe"))(numbers =>
            MessageResponse.AllExtensionNumbersResponse(ExtensionNumberResponse(tpe, numbers))
          )
      case MessageRequest.Empty                          => error(GrpcStatusCode.Unimplemented, "No message_request set")
    }

  private def listServices(services: List[String]): MessageResponse =
    MessageResponse.ListServicesResponse(ListServiceResponse(services.map(ServiceResponse(_))))

  private def descriptors(found: Option[List[ByteString]], notFound: => String): MessageResponse =
    found.fold(error(GrpcStatusCode.NotFound, notFound))(files =>
      MessageResponse.FileDescriptorResponse(FileDescriptorResponse(files))
    )

  private def error(code: GrpcStatusCode, message: String): MessageResponse =
    MessageResponse.ErrorResponse(ErrorResponse(code.value, message))

}
