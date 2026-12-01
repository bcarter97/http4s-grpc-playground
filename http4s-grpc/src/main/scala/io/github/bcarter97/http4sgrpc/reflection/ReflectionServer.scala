package io.github.bcarter97.http4sgrpc.reflection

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

/** gRPC server reflection (v1) for http4s-grpc services, so tools like grpcurl work without the .proto files.
  *
  * The reflection service describes itself too, matching grpc-java's `ProtoReflectionService`.
  */
object ReflectionServer {

  def apply[F[_]](files: GeneratedFileObject*): ServerReflection[F] = {
    val index = ReflectionIndex(ReflectionProto :: files.toList)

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
  }

  def routes[F[_] : Temporal](files: GeneratedFileObject*): HttpRoutes[F] =
    ServerReflection.toRoutes(ReflectionServer[F](files*))

  private def respond(index: ReflectionIndex, request: MessageRequest): MessageResponse =
    request match {
      case MessageRequest.ListServices(_)                => listServices(index.services)
      case MessageRequest.FileByFilename(name)           => descriptors(index.fileByName(name), s"File not found: $name")
      case MessageRequest.FileContainingSymbol(symbol)   =>
        descriptors(index.fileContainingSymbol(symbol), s"Symbol not found: $symbol")
      case MessageRequest.FileContainingExtension(ext)   =>
        error(GrpcStatusCode.NotFound, s"Extension not found: ${ext.containingType}(${ext.extensionNumber})")
      case MessageRequest.AllExtensionNumbersOfType(tpe) => error(GrpcStatusCode.NotFound, s"Type not found: $tpe")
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
