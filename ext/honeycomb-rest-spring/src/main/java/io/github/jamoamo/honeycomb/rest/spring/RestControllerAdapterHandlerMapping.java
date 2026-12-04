/*
 * The MIT License
 *
 * Copyright 2026 James Amoore.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package io.github.jamoamo.honeycomb.rest.spring;

import io.github.jamoamo.honeycomb.rest.ApiRoute;
import io.github.jamoamo.honeycomb.rest.ApiRouteMatcher;
import io.github.jamoamo.honeycomb.rest.HandlerMethod;
import io.github.jamoamo.honeycomb.rest.PathTemplateParser;
import io.github.jamoamo.honeycomb.rest.adapter.Endpoint;
import io.github.jamoamo.honeycomb.rest.adapter.HeaderParam;
import io.github.jamoamo.honeycomb.rest.adapter.PathVariable;
import io.github.jamoamo.honeycomb.rest.adapter.QueryParam;
import io.github.jamoamo.honeycomb.rest.adapter.RestControllerAdapter;
import io.github.jamoamo.honeycomb.rest.auth.CurrentPrincipal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.handler.AbstractHandlerMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;

/**
 * Handler mapping that registers the {@link Endpoint} methods of every bean annotated with
 * {@link RestControllerAdapter} and matches incoming requests to them.
 *
 * @author James Amoore
 * @since 1.0.0
 */
public final class RestControllerAdapterHandlerMapping extends AbstractHandlerMapping
{
   /**
    * The default order of this handler mapping.
    *
    * <p>
    * {@link AbstractHandlerMapping} orders itself last of all, but Spring's static resource mapping sits at
    * {@link org.springframework.core.Ordered#LOWEST_PRECEDENCE} {@code - 1} and matches {@code /**}, so a
    * mapping left at the default is never consulted and every endpoint surfaces as a missing static resource.
    * Endpoints are therefore matched just after the annotated controllers of
    * {@code RequestMappingHandlerMapping}, which orders itself at {@code 0}.
    * </p>
    */
   public static final int DEFAULT_ORDER = 1;

   private final ApiRouteMatcher matcher;

   /**
    * Constructor.
    *
    * @param pathTemplateParser the parser used to compile endpoint route templates
    */
   public RestControllerAdapterHandlerMapping(final PathTemplateParser pathTemplateParser)
   {
      this.matcher = new ApiRouteMatcher(pathTemplateParser);
      setOrder(DEFAULT_ORDER);
   }

   /**
    * Registers the routes of every {@link RestControllerAdapter} bean in the application context.
    */
   @Override
   protected void initApplicationContext()
   {
      super.initApplicationContext();
      getApplicationContext().getBeansWithAnnotation(RestControllerAdapter.class)
         .forEach((name, bean) -> registerRoutes(bean));
   }

   /**
    * Looks up the handler for the request.
    *
    * @param request the request to find a handler for
    * @return the matched route, or {@code null} when no route matches
    */
   @Override
   protected Object getHandlerInternal(final HttpServletRequest request)
   {
      return matcher.lookupPath(new ServletRestRequest(request));
   }

   private void registerRoutes(final Object adapterBean)
   {
      RestControllerAdapter adapter = adapterBean.getClass().getAnnotation(RestControllerAdapter.class);
      String basePath = basePath(adapter);

      for (Method m : adapterBean.getClass().getMethods())
      {
         Endpoint ep = m.getAnnotation(Endpoint.class);
         if (ep != null)
         {
            validateEndpointParameters(m);
            matcher.registerRoute(
               new ApiRoute(basePath + ep.path(), ep.method()),
               new HandlerMethod(adapterBean, m));
         }
      }
   }

   private static String basePath(final RestControllerAdapter adapter)
   {
      if (!adapter.fullPath().isEmpty())
      {
         return adapter.fullPath();
      }
      if (!adapter.version().isEmpty())
      {
         return "/api/" + adapter.version() + adapter.apiPath();
      }

      return adapter.apiPath();
   }

   private static void validateEndpointParameters(final Method method)
   {
      long bodyParameters = Arrays.stream(method.getParameters())
         .filter(RestControllerAdapterHandlerMapping::isBodyParameter)
         .count();
      if (bodyParameters > 1)
      {
         throw new IllegalStateException(
            "@Endpoint methods may declare at most one request-body parameter: " + method);
      }
   }

   /**
    * A parameter is bound to the request body unless another resolver claims it: path variables, query and header
    * parameters, and the current principal.
    *
    * @param parameter the endpoint method parameter
    * @return whether the parameter is bound to the request body
    */
   private static boolean isBodyParameter(final Parameter parameter)
   {
      return !parameter.isAnnotationPresent(PathVariable.class)
         && !parameter.isAnnotationPresent(QueryParam.class)
         && !parameter.isAnnotationPresent(HeaderParam.class)
         && !parameter.isAnnotationPresent(CurrentPrincipal.class);
   }
}
